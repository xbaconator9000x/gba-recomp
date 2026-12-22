package io.github.gbarecomp.mobile;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

public final class MainActivity extends Activity {
    static { System.loadLibrary("gba_android_player"); }
    private static native int nativeOpen(byte[] rom, String savePath, String compilerPath);
    private static native long nativeExecuted();
    private static native int nativeFrame(int pressed, int[] pixels, short[] audio);
    private static native int nativeSave();
    private static final int OPEN_ROM = 11, MAX_ROM = 32*1024*1024;
    private final ExecutorService player = Executors.newSingleThreadExecutor();
    private final AtomicInteger touch = new AtomicInteger(), pad = new AtomicInteger();
    private final AtomicBoolean drawQueued = new AtomicBoolean();
    private volatile boolean running, loaded, active, destroyed;
    private volatile int compiledBlocks;
    private TextView status;
    private Button open;
    private Screen screen;
    private int uiGeneration;
    private volatile int playbackGeneration;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = column();
        root.setBackgroundColor(0xff172031);
        setContentView(root);
        LinearLayout top = row(); top.setGravity(Gravity.CENTER_VERTICAL);
        open = new Button(this); open.setText("Open ROM");
        open.setOnClickListener(v -> pickRom()); top.addView(open);
        status = new TextView(this); status.setTextColor(Color.WHITE); status.setPadding(dp(10),0,dp(6),0);
        status.setText("Android preview • Select your own GBA ROM");
        top.addView(status,new LinearLayout.LayoutParams(0,dp(42),1));
        root.addView(top);
        LinearLayout play = row(); play.setGravity(Gravity.CENTER); play.setMotionEventSplittingEnabled(true);
        root.addView(play,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout left = column(); left.setGravity(Gravity.CENTER); left.setMotionEventSplittingEnabled(true);
        play.addView(left,new LinearLayout.LayoutParams(dp(132),-1));
        left.addView(control("L", 1<<9),new LinearLayout.LayoutParams(dp(58),dp(42)));
        LinearLayout r1=row(); r1.setGravity(Gravity.CENTER);
        r1.addView(control("▲",1<<6), new LinearLayout.LayoutParams(dp(48),dp(46))); left.addView(r1);
        LinearLayout r2=row(); r2.setGravity(Gravity.CENTER);
        r2.addView(control("◀",1<<5),new LinearLayout.LayoutParams(dp(46),dp(48)));
        r2.addView(control("▶",1<<4),new LinearLayout.LayoutParams(dp(46),dp(48))); left.addView(r2);
        LinearLayout r3=row(); r3.setGravity(Gravity.CENTER);
        r3.addView(control("▼",1<<7),new LinearLayout.LayoutParams(dp(48),dp(46))); left.addView(r3);
        left.addView(control("SELECT",1<<2),new LinearLayout.LayoutParams(dp(88),dp(42)));

        screen=new Screen(); play.addView(screen,new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout right=column(); right.setGravity(Gravity.CENTER); right.setMotionEventSplittingEnabled(true);
        play.addView(right,new LinearLayout.LayoutParams(dp(116),-1));
        right.addView(control("R",1<<8),new LinearLayout.LayoutParams(dp(58),dp(42)));
        LinearLayout ab=row(); ab.setGravity(Gravity.CENTER);
        ab.addView(control("B",1<<1),new LinearLayout.LayoutParams(dp(52),dp(62)));
        ab.addView(control("A",1),new LinearLayout.LayoutParams(dp(52),dp(62))); right.addView(ab);
        right.addView(control("START",1<<3),new LinearLayout.LayoutParams(dp(88),dp(42)));
    }
    private int dp(int x) { return Math.round(x*getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); return l; }
    private Button control(String name,int bit) {
        Button b=new Button(this); b.setText(name); b.setMinWidth(0); b.setMinimumWidth(0); b.setPadding(0,0,0,0);
        b.setOnTouchListener((v,e)->{
            switch(e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: touch.getAndUpdate(n->n|bit); v.setPressed(true); return true;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                    touch.getAndUpdate(n->n&~bit); v.setPressed(false); return true;
                default: return true;
            }
        });
        return b;
    }
    private int padBit(int key) {
        switch(key) {
            case KeyEvent.KEYCODE_BUTTON_A: return 1;
            case KeyEvent.KEYCODE_BUTTON_B: case KeyEvent.KEYCODE_BUTTON_X: return 2;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return 4;
            case KeyEvent.KEYCODE_BUTTON_START: return 8;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 16;
            case KeyEvent.KEYCODE_DPAD_LEFT: return 32;
            case KeyEvent.KEYCODE_DPAD_UP: return 64;
            case KeyEvent.KEYCODE_DPAD_DOWN: return 128;
            case KeyEvent.KEYCODE_BUTTON_R1: return 256;
            case KeyEvent.KEYCODE_BUTTON_L1: return 512;
            default: return 0;
        }
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int bit=padBit(event.getKeyCode());
        if (bit!=0) {
            if(event.getAction()==KeyEvent.ACTION_DOWN) pad.getAndUpdate(n->n|bit);
            else if(event.getAction()==KeyEvent.ACTION_UP) pad.getAndUpdate(n->n&~bit);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
    private void pickRom() {
        stopLoop();
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(i,OPEN_ROM); }
        catch(Exception e) { status.setText("ROM picker unavailable: "+e.getMessage()); startLoop(); }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=OPEN_ROM)return;
        if(result!=RESULT_OK || data==null || data.getData()==null){ startLoop(); return; }
        Uri uri=data.getData(); stopLoop(); open.setEnabled(false);
        status.setText("Loading cartridge…");
        final int generation=++uiGeneration;
        playbackGeneration=generation;
        player.execute(()-> {
            try {
                byte[] bytes;
                try(InputStream in=getContentResolver().openInputStream(uri);
                    ByteArrayOutputStream buf=new ByteArrayOutputStream()) {
                    if(in==null)throw new IllegalStateException("Document could not be opened");
                    byte[] chunk=new byte[65536]; int n,total=0;
                    while((n=in.read(chunk))!=-1) {
                        total+=n; if(total>MAX_ROM) throw new IllegalArgumentException("ROM exceeds 32 MiB");
                        buf.write(chunk,0,n);
                    }
                    bytes=buf.toByteArray();
                }
                if(bytes.length<192)throw new IllegalArgumentException("Not a GBA cartridge image");
                byte[] digest=MessageDigest.getInstance("SHA-256").digest(bytes);
                StringBuilder key=new StringBuilder();
                for(byte b:digest)key.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                File saves=new File(getFilesDir(),"saves"); if(!saves.isDirectory()&&!saves.mkdirs())throw new IllegalStateException("Save folder unavailable");
                File save=new File(saves,key+".sav");
                File compiler=new File(getApplicationInfo().nativeLibraryDir,"libtcc.so");
                compiledBlocks=nativeOpen(bytes,save.getAbsolutePath(),compiler.isFile()?compiler.getAbsolutePath():"");
                loaded=true;
                runOnUiThread(()->{ if(destroyed)return; status.setText(compiledBlocks>0?"Hybrid • "+compiledBlocks+" translated blocks":"Interpreter fallback • cartridge loaded");open.setEnabled(true);startLoop(); });
            } catch(Exception e) {
                runOnUiThread(()->{ if(destroyed)return; status.setText("Could not load: "+e.getMessage());open.setEnabled(true);startLoop(); });
            }
        });
    }
    private void startLoop() {
        if(!active||!loaded||running||destroyed)return;
        running=true;
        final int generation=++uiGeneration; playbackGeneration=generation;
        player.execute(()->play(generation));
    }
    private void stopLoop() { running=false;playbackGeneration=++uiGeneration;touch.set(0);pad.set(0); }
    private AudioTrack makeAudio() {
        try {
            int min=AudioTrack.getMinBufferSize(65536,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0)return null;
            AudioTrack a=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(65536).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(Math.max(min*2,16384)).setTransferMode(AudioTrack.MODE_STREAM).build();
            if(a.getState()!=AudioTrack.STATE_INITIALIZED){a.release();return null;}a.play();return a;
        }catch(Exception e){return null;}
    }
    private void play(int generation) {
        AudioTrack audio=makeAudio();
        int[] pixels=new int[240*160]; short[] samples=new short[4096];
        long next=System.nanoTime(),lastSave=next;
        try {
            while(running && generation==playbackGeneration) {
                int n=nativeFrame(touch.get()|pad.get(),pixels,samples);
                if(audio!=null&&n>0)audio.write(samples,0,n,AudioTrack.WRITE_NON_BLOCKING);
                if(drawQueued.compareAndSet(false,true)) {
                    int[] f=pixels.clone();
                    runOnUiThread(()->{ try { if(!destroyed&&generation==playbackGeneration)screen.update(f); }finally{ drawQueued.set(false); } });
                }
                long now=System.nanoTime();
                if(now-lastSave>1_000_000_000L){nativeSave();lastSave=now;
                    if(compiledBlocks>0){long executed=nativeExecuted();runOnUiThread(()->{if(generation==playbackGeneration)status.setText("Hybrid • "+compiledBlocks+" blocks • "+executed+" native calls");});}
                }
                next+=16_742_706L;if(next<now-33_000_000L)next=now;
                if(next>now)LockSupport.parkNanos(next-now);
            }
            nativeSave();
        } catch(Exception e) {
            runOnUiThread(()->{ if(generation==playbackGeneration){running=false;status.setText("Playback stopped: "+e.getMessage());} });
        } finally { if(audio!=null){audio.pause();audio.flush();audio.release();} }
    }
    @Override protected void onResume(){super.onResume();active=true;startLoop();}
    @Override protected void onPause(){active=false; stopLoop();player.execute(()->{try{nativeSave();}catch(Exception ignored){}});super.onPause();}
    @Override protected void onDestroy(){destroyed=true;stopLoop();player.shutdown();super.onDestroy();}
    private final class Screen extends View {
        private final Bitmap bitmap=Bitmap.createBitmap(240,160,Bitmap.Config.ARGB_8888);
        private final Paint paint=new Paint(); private final Rect dest=new Rect(); private boolean ready;
        Screen(){super(MainActivity.this);paint.setFilterBitmap(false);}
        void update(int[] pixels){bitmap.setPixels(pixels,0,240,0,0,240,160);ready=true;invalidate();}
        @Override protected void onDraw(Canvas c){
            c.drawColor(Color.BLACK);
            if(!ready)return;
            float scale=Math.min(getWidth()/240f,getHeight()/160f);
            int w=Math.round(240*scale),h=Math.round(160*scale);
            dest.set((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);
            c.drawBitmap(bitmap,null,dest,paint);
        }
    }
}
