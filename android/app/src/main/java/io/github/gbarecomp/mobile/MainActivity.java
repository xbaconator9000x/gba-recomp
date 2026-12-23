package io.github.gbarecomp.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.InputDevice;
import java.util.HashSet;
import java.util.Set;
import java.io.OutputStream;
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
    private static native int nativeLoadHd(byte[] pack);
    private static native int nativeDisableHd();
    private static native byte[] nativeExportSave();
    private static native int nativeImportSave(byte[] bytes);
    private static native int nativeReset();
    private static native int nativeSlotMask();
    private static native int nativeSaveSlot(int slot);
    private static native int nativeLoadSlot(int slot);
    private static native int nativeRewindEnable(int enable);
    private static native int nativeRewindAvailable();
    private static native int nativeRewind(int samples);
    private static native int nativeRewindFrame(int samples,int[] pixels);
    private static final int OPEN_ROM = 11, IMPORT_SAVE=12, EXPORT_SAVE=13, EXPORT_SCREEN=14, IMPORT_STICKER=15, IMPORT_HD=16, MAX_HD=48*1024*1024, MAX_ROM = 32*1024*1024;
    private final ExecutorService player = Executors.newSingleThreadExecutor();
    private final AtomicInteger touch = new AtomicInteger(), pad = new AtomicInteger(), analog = new AtomicInteger();
    private final Set<Integer> heldKeys=new HashSet<>();
    private final int[] remapped=new int[10];
    private final String[] gbaNames={"A","B","Select","Start","Right","Left","Up","Down","R","L"};
    private final int[] defaultKeys={KeyEvent.KEYCODE_BUTTON_A,KeyEvent.KEYCODE_BUTTON_B,KeyEvent.KEYCODE_BUTTON_SELECT,KeyEvent.KEYCODE_BUTTON_START,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_BUTTON_R1,KeyEvent.KEYCODE_BUTTON_L1};
    private int bindIndex=-1;
    private AlertDialog mappingDialog;
    private SharedPreferences settings;
    private volatile int speed=1;
    // Explicit cartridge-session opt-in. A new ROM never inherits another pack.
    private volatile int hdScale=1;
    private int displayPixelCount(){return 240*160*hdScale*hdScale;}
    private volatile boolean muted;
    private boolean immersive;
    private volatile boolean rewindEnabled;
    private int rewindSamples, rewindEpoch;
    private boolean rewinding;
    private final android.os.Handler transportHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private byte[] pendingScreen;
    private float deadzone=.25f;
    private boolean busy, menuOpen, paused;
    private String gameName="cartridge";
    private final AtomicBoolean drawQueued = new AtomicBoolean();
    private volatile boolean running, loaded, active, destroyed;
    private volatile int compiledBlocks;
    private TextView status;
    private LinearLayout launcher;
    private Button open;
    private Screen screen;
    private PlayerControls controls;
    private int uiGeneration;
    private volatile int playbackGeneration;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        settings=getSharedPreferences("player",MODE_PRIVATE);
        muted=settings.getBoolean("muted",false);rewindEnabled=settings.getBoolean("rewind",false);immersive=settings.getBoolean("immersive",true);applyImmersive();
        speed=settings.getInt("speed",1);if(speed!=0&&speed!=1&&speed!=2&&speed!=3&&speed!=4)speed=1;
        deadzone=settings.getFloat("deadzone",.25f);
        for(int i=0;i<10;i++)remapped[i]=settings.getInt("key"+i,defaultKeys[i]);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = column();
        root.setBackgroundColor(0xff172031);
        setContentView(root);
        LinearLayout top = row(); launcher=top; top.setGravity(Gravity.CENTER_VERTICAL);
        open = new Button(this); open.setText("Open ROM");
        open.setOnClickListener(v -> pickRom()); top.addView(open);
        Button menu=new Button(this);menu.setText("Menu");menu.setOnClickListener(v->showMenu());top.addView(menu);
        status = new TextView(this); status.setTextColor(Color.WHITE); status.setPadding(dp(10),0,dp(6),0);
        status.setText("Android preview • Select your own GBA ROM");
        top.addView(status,new LinearLayout.LayoutParams(0,dp(42),1));
        root.addView(top);
        screen=new Screen();
        controls=new PlayerControls(this,screen,touch::set,this::quickAction);
        root.addView(controls,new LinearLayout.LayoutParams(-1,0,1));
        refreshTransport();
    }
    private void refreshTransport(){
        if(controls!=null)controls.setTransportState(speed,rewindEnabled,rewindSamples,rewinding);
    }
    private void quickAction(int id){
        if(id==TransportControls.REWIND_HOLD_END){endInlineRewind();return;}
        if(busy||menuOpen||rewinding)return;
        switch(id){
            case StickerLayout.IMPORT:pickSticker();break;
            case ControlLayout.MENU:showMenu();break;
            case ControlLayout.SAVE:showSlots(true);break;
            case ControlLayout.LOAD:showSlots(false);break;
            case TransportControls.SPEED_SLOWER:
            case TransportControls.SPEED_TOGGLE:
            case TransportControls.SPEED_FASTER:
                int next=TransportControls.nextSpeed(speed,id);
                if(next!=speed){stopLoop();speed=next;settings.edit().putInt("speed",speed).apply();refreshTransport();startLoop();}
                break;
            case ControlLayout.REWIND:
                if(!loaded){report("Open a ROM to use rewind");break;}
                stopLoop();
                if(!rewindEnabled)changeRewind(true);else performRewind(TransportControls.TAP_SAMPLES);
                break;
            case TransportControls.REWIND_HOLD_START:beginInlineRewind();break;
        }
    }
    private void beginInlineRewind(){
        if(!loaded){report("Open a ROM to use rewind");return;}
        if(!rewindEnabled){stopLoop();changeRewind(true);return;}
        // Suspend emulation without cancelling the finger that started rewind.
        running=false;playbackGeneration=++uiGeneration;
        touch.set(0);pad.set(0);analog.set(0);heldKeys.clear();controls.clearGameInput();
        rewinding=true;int epoch=++rewindEpoch;refreshTransport();holdRewindStep(epoch);
    }
    private void endInlineRewind(){
        if(!rewinding)return;
        rewinding=false;rewindEpoch++;transportHandler.removeCallbacksAndMessages(null);refreshTransport();startLoop();
    }
    private void holdRewindStep(int epoch){
        if(!rewinding||epoch!=rewindEpoch||busy||destroyed)return;
        busy=true;
        player.execute(()->{
            int restored=0,remaining=0;String error=null;int[] pixels=new int[displayPixelCount()];
            try{restored=nativeRewindFrame(TransportControls.HOLD_SAMPLES,pixels);remaining=nativeRewindAvailable();}
            catch(Exception e){error=e.getMessage();}
            final int count=restored,left=remaining;final String failure=error;
            runOnUiThread(()->{
                if(destroyed)return;busy=false;rewindSamples=left;
                if(count>0)screen.update(pixels);
                if(failure!=null){report("Rewind failed: "+failure);endInlineRewind();startLoop();}
                else if(count==0){endInlineRewind();startLoop();}
                else if(rewinding&&epoch==rewindEpoch)transportHandler.postDelayed(()->holdRewindStep(epoch),TransportControls.REPEAT_MS);
                else startLoop();
                refreshTransport();
            });
        });
    }
    private void report(String message){
        status.setText(message);
        if(launcher.getVisibility()!=View.VISIBLE)android.widget.Toast.makeText(this,message,android.widget.Toast.LENGTH_SHORT).show();
    }
    @Override public void onBackPressed(){
        if(controls!=null&&controls.isEditing()){controls.finishEditing();return;}
        if(rewinding){controls.clearInput();return;}
        if(loaded&&!menuOpen&&!busy){showMenu();return;}
        super.onBackPressed();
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
        int bits=0;
        for(int i=0;i<10;i++)if(remapped[i]==key)bits|=1<<i;
        if(key==KeyEvent.KEYCODE_BUTTON_X&&remapped[1]==KeyEvent.KEYCODE_BUTTON_B)bits|=2;
        return bits;
    }
    private void updatePad() {
        int bits=0; for(int k:heldKeys)bits|=padBit(k);pad.set(bits);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code=event.getKeyCode();
        if(bindIndex>=0 && event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0 && code!=KeyEvent.KEYCODE_BACK) {
            for(int i=0;i<10;i++)if(i!=bindIndex&&remapped[i]==code) {
                report("Button already assigned to "+gbaNames[i]);return true;
            }
            remapped[bindIndex]=code;settings.edit().putInt("key"+bindIndex,code).apply();
            bindIndex=-1;if(mappingDialog!=null)mappingDialog.dismiss();
            heldKeys.clear();updatePad();showControllerSettings();return true;
        }
        int bit=padBit(code);
        if (bit!=0) {
            if(event.getAction()==KeyEvent.ACTION_DOWN) heldKeys.add(code);
            else if(event.getAction()==KeyEvent.ACTION_UP) heldKeys.remove(code);
            updatePad();return true;
        }
        return super.dispatchKeyEvent(event);
    }
    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        if((event.getSource()&InputDevice.SOURCE_JOYSTICK)==InputDevice.SOURCE_JOYSTICK && event.getAction()==MotionEvent.ACTION_MOVE) {
            float x=event.getAxisValue(MotionEvent.AXIS_X),y=event.getAxisValue(MotionEvent.AXIS_Y);
            float hx=event.getAxisValue(MotionEvent.AXIS_HAT_X),hy=event.getAxisValue(MotionEvent.AXIS_HAT_Y);
            if(Math.abs(hx)>=.5f)x=hx;if(Math.abs(hy)>=.5f)y=hy;
            int bits=(x>deadzone?16:x<-deadzone?32:0)|(y>deadzone?128:y<-deadzone?64:0);
            analog.set(bits);return true;
        }
        return super.onGenericMotionEvent(event);
    }
    private void showMenu() {
        if(busy||menuOpen)return;
        stopLoop();menuOpen=true;
        String[] entries={paused?"Resume":"Resume game","Open ROM","Save backup (export .sav)","Restore backup (import .sav)","Speed: "+speedLabel(),"Controller setup","Skins and control layout","Pause game","Recent ROMs","Reset cartridge","Capture game screenshot",muted?"Sound: Off":"Sound: On","Fullscreen: "+(immersive?"On":"Off"),"Save state","Load state","Rewind","Runtime details","Experimental HD: "+(hdScale==1?"Off":hdScale+"×")};
        AlertDialog d=new AlertDialog.Builder(this).setTitle("GBA-Recomp").setItems(entries,(dialog,which)->{
            menuOpen=false;
            switch(which) {
                case 0:paused=false;startLoop();break;
                case 1:pickRom();break;
                case 2:pickSave(false);break;
                case 3:confirmImport();break;
                case 4:showSpeed();break;
                case 5:showControllerSettings();break;
                case 6:controls.showSettings();startLoop();break;
                case 7:paused=true;report("Paused • "+gameName);break;
                case 8:showRecent();break;
                case 9:confirmReset();break;
                case 10:pickScreenExport();break;
                case 11:muted=!muted;settings.edit().putBoolean("muted",muted).apply();startLoop();break;
                case 12:immersive=!immersive;settings.edit().putBoolean("immersive",immersive).apply();applyImmersive();startLoop();break;
                case 13:showSlots(true);break;
                case 14:showSlots(false);break;
                case 15:showRewind();break;
                case 17:showHd();break;
                case 16:new AlertDialog.Builder(this).setTitle("Runtime details").setMessage(gameName+"\n"+status.getText()).setPositiveButton("OK",(detail,w)->startLoop()).setOnCancelListener(detail->startLoop()).show();break;
            }
        }).setNegativeButton("Close",(dialog,which)->{menuOpen=false;startLoop();}).create();
        d.setOnCancelListener(dialog->{menuOpen=false;startLoop();});d.show();
    }
    private String speedLabel(){return speed==0?"Unlimited":speed+"×";}
    private void showSlots(boolean saving){
        if(!loaded){report("Open a ROM to use save states");return;}
        stopLoop();menuOpen=true;
        player.execute(()->{
            try {
                int mask=nativeSlotMask();
                runOnUiThread(()->{
                    if(destroyed)return;String[] labels=new String[5];for(int i=0;i<5;i++)labels[i]="Slot "+(i+1)+(((mask&(1<<i))!=0)?" • saved":" • empty");
                    AlertDialog d=new AlertDialog.Builder(this).setTitle(saving?"Save state (experimental)":"Load state (experimental)").setItems(labels,(dialog,i)->{
                        boolean exists=(mask&(1<<i))!=0;
                        if(!saving&&!exists){showSlots(false);return;}
                        if(saving&&exists){
                            AlertDialog confirm=new AlertDialog.Builder(this).setMessage("Replace save state in slot "+(i+1)+"?").setPositiveButton("Replace",(a,b)->performSlot(true,i)).setNegativeButton("Cancel",(a,b)->showSlots(true)).create();
                            confirm.setOnCancelListener(a->showSlots(true));confirm.show();
                        }else performSlot(saving,i);
                    }).setNegativeButton("Cancel",(dialog,i)->{menuOpen=false;startLoop();}).create();d.setOnCancelListener(dialog->{menuOpen=false;startLoop();});d.show();
                });
            }catch(Exception e){runOnUiThread(()->{menuOpen=false;report("Save states unavailable: "+e.getMessage());startLoop();});}
        });
    }
    private void performSlot(boolean saving,int slot){
        menuOpen=false;busy=true;
        player.execute(()->{String message;try{
            if(saving)nativeSaveSlot(slot);else nativeLoadSlot(slot);
            message=(saving?"Saved state ":"Loaded state ")+(slot+1);
        }catch(Exception e){message="State operation failed: "+e.getMessage();}
        final String result=message;runOnUiThread(()->{busy=false;report(result);if(!saving)paused=false;startLoop();});});
    }
    private void showRewind(){
        if(!loaded){report("Open a ROM to use rewind");return;}
        stopLoop();menuOpen=true;
        player.execute(()->{
            try {
                int available=nativeRewindAvailable();
                runOnUiThread(()->{
                    if(destroyed)return;
                    String[] choices=rewindEnabled?new String[]{"Rewind 3 s","Rewind 5 s","Rewind 10 s","Rewind 15 s","Turn rewind off"}:new String[]{"Enable rewind"};
                    AlertDialog d=new AlertDialog.Builder(this).setTitle(rewindEnabled?"Rewind • ~"+(available/2.0)+" s captured":"Rewind is off").setItems(choices,(dialog,i)->{
                        if(!rewindEnabled){changeRewind(true);return;}if(i==4){changeRewind(false);return;}
                        int[] seconds={3,5,10,15};performRewind(seconds[i]*2);
                    }).setNegativeButton("Cancel",(dialog,i)->{menuOpen=false;startLoop();}).create();d.setOnCancelListener(dialog->{menuOpen=false;startLoop();});d.show();
                });
            }catch(Exception e){runOnUiThread(()->{menuOpen=false;report("Rewind unavailable: "+e.getMessage());startLoop();});}
        });
    }
    private void changeRewind(boolean enabled){
        busy=true;menuOpen=false;
        player.execute(()->{String message;try{nativeRewindEnable(enabled?1:0);rewindEnabled=enabled;settings.edit().putBoolean("rewind",enabled).apply();message=enabled?"Rewind enabled; recording history":"Rewind disabled";}
        catch(Exception e){message="Rewind unavailable: "+e.getMessage();}
        final String result=message;runOnUiThread(()->{busy=false;rewindSamples=0;refreshTransport();report(result);startLoop();});});
    }
    private void performRewind(int samples){
        busy=true;menuOpen=false;
        player.execute(()->{
            int restored=0,remaining=0;String message;int[] pixels=new int[displayPixelCount()];
            try{restored=nativeRewindFrame(samples,pixels);remaining=nativeRewindAvailable();message=restored==0?"No rewind history yet":"Rewound approximately "+(restored/2.0)+" s";}
            catch(Exception e){message="Rewind failed: "+e.getMessage();}
            final String result=message;final int count=restored,left=remaining;
            runOnUiThread(()->{if(destroyed)return;busy=false;rewindSamples=left;if(count>0)screen.update(pixels);paused=false;refreshTransport();report(result);startLoop();});
        });
    }
    private void showSpeed(){
        menuOpen=true;int[] values={1,2,3,4,0};String[] names={"1× Normal","2×","3×","4×","Unlimited"};
        int selected=0;for(int i=0;i<values.length;i++)if(values[i]==speed)selected=i;
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Playback speed (audio muted above 1×)").setSingleChoiceItems(names,selected,(dialog,which)->{
            speed=values[which];settings.edit().putInt("speed",speed).apply();refreshTransport();dialog.dismiss();menuOpen=false;startLoop();
        }).setNegativeButton("Cancel",(dialog,which)->{menuOpen=false;startLoop();}).create();
        d.setOnCancelListener(dialog->{menuOpen=false;startLoop();});d.show();
    }
    private void showControllerSettings(){
        menuOpen=true;String[] entries=new String[12];for(int i=0;i<10;i++)entries[i]=gbaNames[i]+": "+KeyEvent.keyCodeToString(remapped[i]);
        entries[10]="Stick deadzone: "+Math.round(deadzone*100)+"%";entries[11]="Reset all bindings";
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Controller / joypad").setItems(entries,(dialog,i)->{
            if(i<10){
                bindIndex=i;
                mappingDialog=new AlertDialog.Builder(this).setTitle("Press button for "+gbaNames[i]).setNegativeButton("Cancel",(a,b)->{bindIndex=-1;showControllerSettings();}).create();
                mappingDialog.setOnKeyListener((a,key,event)->{if(key!=KeyEvent.KEYCODE_BACK){dispatchKeyEvent(event);return true;}return false;});
                mappingDialog.setOnCancelListener(a->{bindIndex=-1;showControllerSettings();});mappingDialog.show();
            } else if(i==10){
                float[] vals={.15f,.25f,.35f,.5f};String[] labels={"15%","25%","35%","50%"};
                AlertDialog dd=new AlertDialog.Builder(this).setTitle("Left stick deadzone").setItems(labels,(a,j)->{
                    deadzone=vals[j];settings.edit().putFloat("deadzone",deadzone).apply();showControllerSettings();
                }).setNegativeButton("Back",(a,b)->showControllerSettings()).create();dd.setOnCancelListener(a->showControllerSettings());dd.show();
            }else{SharedPreferences.Editor prefs=settings.edit();for(int k=0;k<10;k++){remapped[k]=defaultKeys[k];prefs.remove("key"+k);}prefs.apply();showControllerSettings();}
        }).setNegativeButton("Done",(dialog,i)->{menuOpen=false;startLoop();}).create();
        d.setOnCancelListener(dialog->{menuOpen=false;startLoop();});d.show();
    }
    private void confirmImport(){
        if(!loaded){report("Open a ROM before importing a save");startLoop();return;}
        menuOpen=true;
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Replace current cartridge save?")
            .setMessage("The existing .sav will be backed up privately and the game will restart with the imported save. Use a .sav for this exact ROM.")
            .setPositiveButton("Choose save",(dialog,which)->{menuOpen=false;pickSave(true);})
            .setNegativeButton("Cancel",(dialog,which)->{menuOpen=false;startLoop();}).create();
        d.setOnCancelListener(dialog->{menuOpen=false;startLoop();});d.show();
    }
    private void pickSave(boolean importSave){
        if(!loaded){report("Open a ROM before transferring a save");startLoop();return;}
        stopLoop();busy=true;
        Intent intent=new Intent(importSave?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT);
        intent.setType(importSave?"*/*":"application/octet-stream");intent.addCategory(Intent.CATEGORY_OPENABLE);
        if(!importSave)intent.putExtra(Intent.EXTRA_TITLE,gameName.replaceAll("[^a-zA-Z0-9._ -]","_")+".sav");
        try{startActivityForResult(intent,importSave?IMPORT_SAVE:EXPORT_SAVE);}
        catch(Exception e){busy=false;report("Save picker unavailable: "+e.getMessage());startLoop();}
    }
    private byte[] readBounded(Uri uri,int max)throws Exception{
        try(InputStream in=getContentResolver().openInputStream(uri);ByteArrayOutputStream buf=new ByteArrayOutputStream()){
            if(in==null)throw new IllegalStateException("Document could not be opened");
            byte[] chunk=new byte[65536];int n,total=0;
            while((n=in.read(chunk))!=-1){total+=n;if(total>max)throw new IllegalArgumentException("File exceeds permitted size");buf.write(chunk,0,n);}
            return buf.toByteArray();
        }
    }
    private void transferSave(int request,Uri uri){
        stopLoop();busy=true;open.setEnabled(false);
        player.execute(()->{
            String result;
            try{
                if(request==IMPORT_SAVE){nativeImportSave(readBounded(uri,1024*1024));result="Save imported; old save backed up"; }
                else{byte[] bytes=nativeExportSave();try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IllegalStateException("Cannot open export destination");out.write(bytes);out.flush();
                }result="Exported "+bytes.length+"-byte cartridge save";}
            }catch(Exception e){result="Save transfer failed: "+e.getMessage();}
            final String message=result;
            runOnUiThread(()->{if(destroyed)return;busy=false;open.setEnabled(true);status.setText(message);new AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK",(d,w)->startLoop()).setOnCancelListener(d->startLoop()).show();});
        });
    }
    private void applyImmersive(){
        getWindow().getDecorView().setSystemUiVisibility(immersive?
            View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY:0);
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){
        super.onWindowFocusChanged(hasFocus);if(hasFocus)applyImmersive();else{
            touch.set(0);pad.set(0);analog.set(0);heldKeys.clear();if(controls!=null)controls.clearInput();
        }
    }
    private void rememberRom(Uri uri,String title){
        String u=uri.toString();java.util.ArrayList<String> uris=new java.util.ArrayList<>();java.util.ArrayList<String> names=new java.util.ArrayList<>();
        uris.add(u);names.add(title);
        for(int i=0;i<5;i++){
            String old=settings.getString("romUri"+i,"");if(!old.isEmpty()&&!old.equals(u)&&uris.size()<5){uris.add(old);names.add(settings.getString("romName"+i,"Cartridge"));}
        }
        SharedPreferences.Editor ed=settings.edit();for(int i=0;i<5;i++){if(i<uris.size()){ed.putString("romUri"+i,uris.get(i));ed.putString("romName"+i,names.get(i));}else{ed.remove("romUri"+i);ed.remove("romName"+i);}}ed.apply();
    }
    private void showRecent(){
        java.util.ArrayList<String> uris=new java.util.ArrayList<>(),names=new java.util.ArrayList<>();
        for(int i=0;i<5;i++){String u=settings.getString("romUri"+i,"");if(!u.isEmpty()){uris.add(u);names.add(settings.getString("romName"+i,"Cartridge"));}}
        if(uris.isEmpty()){pickRom();return;}
        menuOpen=true;
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Recent ROMs").setItems(names.toArray(new String[0]),(dialog,which)->{
            menuOpen=false;loadRom(Uri.parse(uris.get(which)));
        }).setNegativeButton("Back",(dialog,which)->{menuOpen=false;startLoop();}).create();d.setOnCancelListener(dialog->{menuOpen=false;startLoop();});d.show();
    }
    private void confirmReset(){
        if(!loaded){startLoop();return;}menuOpen=true;
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Reset cartridge?").setMessage("In-game progress since the last cartridge save will be lost. The .sav is retained.")
            .setPositiveButton("Reset",(dialog,which)->{menuOpen=false;busy=true;player.execute(()->{
                try{nativeReset();runOnUiThread(()->{busy=false;paused=false;startLoop();});}
                catch(Exception e){runOnUiThread(()->{busy=false;report("Reset failed: "+e.getMessage());startLoop();});}
            });}).setNegativeButton("Cancel",(dialog,which)->{menuOpen=false;startLoop();}).create();
        d.setOnCancelListener(dialog->{menuOpen=false;startLoop();});d.show();
    }
    private void pickScreenExport(){
        if(!loaded||!screen.ready){report("No game frame to capture");startLoop();return;}
        ByteArrayOutputStream out=new ByteArrayOutputStream();screen.bitmap.compress(Bitmap.CompressFormat.PNG,100,out);pendingScreen=out.toByteArray();
        busy=true;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("image/png");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_TITLE,gameName+"-screenshot.png");
        try{startActivityForResult(i,EXPORT_SCREEN);}catch(Exception e){pendingScreen=null;busy=false;report("Screenshot picker unavailable");startLoop();}
    }
    private void writeScreen(Uri uri){
        byte[] data=pendingScreen;pendingScreen=null;if(data==null){busy=false;startLoop();return;}
        player.execute(()->{String message;try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IllegalStateException("Cannot open output");out.write(data);message="Screenshot exported";}catch(Exception e){message="Screenshot failed: "+e.getMessage();}
            final String result=message;runOnUiThread(()->{busy=false;report(result);startLoop();});});
    }
    private void pickSticker(){
        if(!controls.canAddSticker()){report("This skin already has eight stickers");return;}
        stopLoop();busy=true;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.setType("image/png");
        intent.addCategory(Intent.CATEGORY_OPENABLE);intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivityForResult(intent,IMPORT_STICKER);}
        catch(Exception e){busy=false;report("PNG picker unavailable: "+e.getMessage());startLoop();}
    }
    private void importSticker(Uri uri){
        player.execute(()->{
            StickerStore.Imported imported=null;String error=null;
            try(InputStream input=getContentResolver().openInputStream(uri)){imported=controls.stickerStore().store(input);}
            catch(Exception|OutOfMemoryError e){error=e.getMessage();}
            final StickerStore.Imported result=imported;final String failure=error;
            runOnUiThread(()->{
                if(destroyed){if(result!=null){controls.stickerStore().delete(result.id);result.bitmap.recycle();}return;}
                busy=false;
                if(result!=null)controls.addImportedSticker(result);else report("Cannot import sticker: "+failure);
                startLoop();
            });
        });
    }
    private void showHd(){
        if(!loaded){report("Open a ROM before importing an HD pack");startLoop();return;}
        stopLoop();menuOpen=true;
        String[] options=hdScale==1?new String[]{"Import ROM-matched HD pack (current session only)"}:new String[]{"Replace HD pack","Turn HD off"};
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Experimental HD • presentation only")
            .setItems(options,(dialog,which)->{
                menuOpen=false;
                if(which==0){pickHd();return;}
                busy=true;player.execute(()->{
                    String message;
                    try{nativeDisableHd();hdScale=1;message="HD off";}catch(Exception e){message="Cannot disable HD: "+e.getMessage();}
                    final String result=message;runOnUiThread(()->{busy=false;report(result);startLoop();});
                });
            }).setNegativeButton("Back",(dialog,which)->{menuOpen=false;startLoop();}).create();
        d.setOnCancelListener(dialog->{menuOpen=false;startLoop();});d.show();
    }
    private void pickHd(){
        stopLoop();busy=true;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivityForResult(i,IMPORT_HD);}
        catch(Exception e){busy=false;report("HD pack picker unavailable: "+e.getMessage());startLoop();}
    }
    private void importHd(Uri uri){
        player.execute(()->{
            String message;
            try{
                int scale=nativeLoadHd(readBounded(uri,MAX_HD));
                if(scale!=2&&scale!=4)throw new IllegalStateException("Unexpected HD scale");
                hdScale=scale;message="Experimental HD "+scale+"× enabled for this session";
            }catch(Exception|OutOfMemoryError e){message="HD pack not loaded: "+e.getMessage();}
            final String result=message;
            runOnUiThread(()->{if(destroyed)return;busy=false;report(result);startLoop();});
        });
    }
    private void pickRom() {
        stopLoop();busy=true;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(i,OPEN_ROM); }
        catch(Exception e) { busy=false;report("ROM picker unavailable: "+e.getMessage()); startLoop(); }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=OPEN_ROM && request!=IMPORT_SAVE && request!=EXPORT_SAVE && request!=EXPORT_SCREEN && request!=IMPORT_STICKER&&request!=IMPORT_HD)return;
        if(result!=RESULT_OK || data==null || data.getData()==null){pendingScreen=null;busy=false; startLoop(); return; }
        if(request==EXPORT_SCREEN){writeScreen(data.getData());return;}
        if(request==IMPORT_STICKER){importSticker(data.getData());return;}
        if(request==IMPORT_HD){importHd(data.getData());return;}
        if(request==IMPORT_SAVE||request==EXPORT_SAVE){transferSave(request,data.getData());return;}
        Uri uri=data.getData();
        try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
        loadRom(uri);
    }
    private void loadRom(Uri uri){
        stopLoop();busy=true;open.setEnabled(false);
        report("Loading cartridge…");
        final int generation=++uiGeneration;
        playbackGeneration=generation;
        player.execute(()-> {
            try {
                byte[] bytes=readBounded(uri,MAX_ROM);
                if(bytes.length<192)throw new IllegalArgumentException("Not a GBA cartridge image");
                byte[] digest=MessageDigest.getInstance("SHA-256").digest(bytes);
                StringBuilder key=new StringBuilder();
                for(byte b:digest)key.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                File saves=new File(getFilesDir(),"saves"); if(!saves.isDirectory()&&!saves.mkdirs())throw new IllegalStateException("Save folder unavailable");
                File save=new File(saves,key+".sav");
                File compiler=new File(getApplicationInfo().nativeLibraryDir,"libtcc.so");
                compiledBlocks=nativeOpen(bytes,save.getAbsolutePath(),compiler.isFile()?compiler.getAbsolutePath():"");
                hdScale=1;
                if(rewindEnabled)try{nativeRewindEnable(1);}catch(Exception e){rewindEnabled=false;settings.edit().putBoolean("rewind",false).apply();}
                String title="cartridge";
                try(android.database.Cursor c=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())title=c.getString(0).replaceFirst("(?i)\\.gba$","");}catch(Exception ignored){}
                final String selectedName=title;
                loaded=true;
                runOnUiThread(()->{ if(destroyed)return;busy=false;paused=false;rewindSamples=0;refreshTransport();gameName=selectedName;rememberRom(uri,selectedName); status.setText(compiledBlocks>0?"Hybrid • "+compiledBlocks+" translated blocks":"Interpreter fallback • cartridge loaded");open.setEnabled(true);launcher.setVisibility(View.GONE);startLoop(); });
            } catch(Exception e) {
                runOnUiThread(()->{ if(destroyed)return;busy=false; report("Could not load: "+e.getMessage());open.setEnabled(true);startLoop(); });
            }
        });
    }
    private void startLoop() {
        if(!active||!loaded||running||destroyed||busy||menuOpen||paused||rewinding)return;
        running=true;
        final int generation=++uiGeneration; playbackGeneration=generation;
        player.execute(()->play(generation));
    }
    private void stopLoop() { rewinding=false;rewindEpoch++;transportHandler.removeCallbacksAndMessages(null);refreshTransport();running=false;playbackGeneration=++uiGeneration;touch.set(0);pad.set(0);analog.set(0);heldKeys.clear(); if(controls!=null)controls.clearInput(); }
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
        AudioTrack audio=speed==1&&!muted?makeAudio():null;
        int[] pixels=new int[displayPixelCount()]; short[] samples=new short[4096];
        long next=System.nanoTime(),lastSave=next,nextDraw=next;
        try {
            while(running && generation==playbackGeneration) {
                int n=nativeFrame(touch.get()|pad.get()|analog.get(),pixels,samples);
                if(audio!=null&&n>0)audio.write(samples,0,n,AudioTrack.WRITE_NON_BLOCKING);
                if(System.nanoTime()>=nextDraw&&drawQueued.compareAndSet(false,true)) {
                    nextDraw=System.nanoTime()+16_000_000L;
                    int[] f=pixels.clone();
                    runOnUiThread(()->{ try { if(!destroyed&&generation==playbackGeneration)screen.update(f); }finally{ drawQueued.set(false); } });
                }
                long now=System.nanoTime();
                if(now-lastSave>1_000_000_000L){nativeSave();lastSave=now;
                    int buffered=rewindEnabled?nativeRewindAvailable():0;
                    long executed=compiledBlocks>0?nativeExecuted():0;
                    runOnUiThread(()->{if(generation==playbackGeneration){rewindSamples=buffered;refreshTransport();if(compiledBlocks>0)status.setText("Hybrid • "+compiledBlocks+" blocks • "+executed+" native calls");}});
                }
                int rate=speed;
                if(rate>0){next+=16_742_706L/rate;if(next<now-33_000_000L)next=now;
                    if(next>now)LockSupport.parkNanos(next-now);
                }else next=now;
            }
            nativeSave();
        } catch(Exception e) {
            runOnUiThread(()->{ if(generation==playbackGeneration){running=false;report("Playback stopped: "+e.getMessage());} });
        } finally { if(audio!=null){audio.pause();audio.flush();audio.release();} }
    }
    @Override protected void onResume(){super.onResume();active=true;startLoop();}
    @Override protected void onPause(){active=false; stopLoop();player.execute(()->{try{nativeSave();}catch(Exception ignored){}});super.onPause();}
    @Override protected void onDestroy(){destroyed=true;stopLoop();player.shutdown();super.onDestroy();}
    private final class Screen extends View {
        private Bitmap bitmap=Bitmap.createBitmap(240,160,Bitmap.Config.ARGB_8888);
        private final Paint paint=new Paint(); private final Rect dest=new Rect(); private boolean ready;
        Screen(){super(MainActivity.this);paint.setFilterBitmap(false);}
        void update(int[] pixels){
            int scale=pixels.length==240*160?1:pixels.length==240*160*4?2:pixels.length==240*160*16?4:0;
            if(scale==0)return;
            int w=240*scale,h=160*scale;
            if(bitmap.getWidth()!=w){Bitmap next=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);bitmap.recycle();bitmap=next;}
            bitmap.setPixels(pixels,0,w,0,0,w,h);ready=true;invalidate();
        }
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
