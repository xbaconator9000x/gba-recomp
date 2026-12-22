package io.github.gbarecomp.mobile;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.InputType;
import android.util.SparseIntArray;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Procedural mobile control skins, with an independent portrait and landscape
 * layout. Contains the supplied screen and a transparent multi-touch layer.
 * The activity combines its emitted mask with physical controller input.
 */
public final class PlayerControls extends FrameLayout {
    private static final String PREFS="player_controls_v1";
    private static final int CLASSIC_DEFAULT=4;
    private static final String[] SKIN_NAMES=SkinColours.NAMES;
    private static final int[][] SKINS=SkinColours.PALETTES;
    private final SharedPreferences prefs;
    private final IntConsumer sink, quickAction;
    private static final int SCREEN=-1;
    private final View screen;
    private final Overlay overlay;
    private final RectF screenRect=new RectF();
    private final ClassicShell classicShell=new ClassicShell();
    private final StickerStore stickerStore;
    private final StickerLayout stickers=new StickerLayout();
    private final java.util.HashMap<String,Bitmap> stickerImages=new java.util.HashMap<>();
    private boolean stickerEditing;
    private int selectedSticker=-1;
    private ControlLayout layout;
    private DisplayLayout display;
    private boolean snap=true;
    private int skin, customTint, customShell, customAccent, selected=ControlLayout.DPAD;
    private boolean tintSet, shellSet, accentSet, editing, initial=true;
    private float opacity=1f;
    private boolean landscape=true;
    private int currentMask;
    private int transportSpeed=1, rewindSamples;
    private boolean recordingRewind, rewinding;
    private int screenL,screenT,screenR,screenB;

    public PlayerControls(Context context, View gameScreen, IntConsumer touchMaskSink, IntConsumer quickActionSink) {
        super(context);
        if(gameScreen==null||touchMaskSink==null)throw new IllegalArgumentException("Screen and mask sink required");
        prefs=context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        stickerStore=new StickerStore(context);
        sink=touchMaskSink;quickAction=quickActionSink;
        screen=gameScreen;
        layout=new ControlLayout(true);
        overlay=new Overlay(context);
        addView(screen,new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT));
        addView(overlay,new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT));
        setClipChildren(true);
        setWillNotDraw(false);
        setMotionEventSplittingEnabled(false); // overlay itself tracks all pointers
        loadProfile(true);
    }

    private String prefix(){return landscape?"landscape_":"portrait_";}
    private void loadProfile(boolean orientation) {
        landscape=orientation;
        layout=new ControlLayout(orientation);
        display=new DisplayLayout(orientation);
        String p=prefix();
        // Old seven-control geometry has a deliberately new full-screen default.
        String savedGeometry=prefs.getString(p+"geometry_v2",null);
        display.decode(prefs.getString(p+"viewport",null));
        snap=prefs.getBoolean(p+"snap",true);
        skin=Math.max(0,Math.min(SKINS.length-1,prefs.getInt(p+"skin",CLASSIC_DEFAULT)));
        if(!layout.decode(savedGeometry)&&classic())layout.classicDefaults();
        // Upgrade the previous standard shortcut dimensions to the wider inline
        // strips without moving them or replacing custom-sized controls.
        if(savedGeometry!=null&&landscape&&!prefs.getBoolean(p+"transport_v1",false)){
            for(int i:new int[]{ControlLayout.SPEED,ControlLayout.REWIND})
                if(Math.abs(layout.size[i]-.19f)<.0001f||Math.abs(layout.size[i]-.23f)<.0001f)layout.size[i]=.26f;
        }
        opacity=ControlLayout.clamp(prefs.getFloat(p+"opacity",skin==3?.52f:.96f),.16f,1f);
        tintSet=prefs.getBoolean(p+"tint_set",false);
        customTint=prefs.getInt(p+"tint",0xff56b29b)|0xff000000;
        shellSet=prefs.getBoolean(p+"shell_set",false);customShell=prefs.getInt(p+"shell",SKINS[skin][0])|0xff000000;
        accentSet=prefs.getBoolean(p+"accent_set",false);customAccent=prefs.getInt(p+"accent",SKINS[skin][5])|0xff000000;
        selected=ControlLayout.DPAD;
        loadStickers();
        setBackgroundColor(shellColour());
        overlay.invalidate();
    }

    private String stickerKey(){return prefix()+"skin_"+skin+"_stickers";}
    private void persistStickers(){prefs.edit().putString(stickerKey(),stickers.encode()).apply();}
    private void loadStickers(){
        stickers.items.clear();
        stickers.decode(prefs.getString(stickerKey(),null));
        stickerImages.clear();selectedSticker=-1;stickerEditing=false;
        for(StickerLayout.Item item:stickers.items){Bitmap b=stickerStore.load(item.id);if(b!=null)stickerImages.put(item.id,b);}
    }
    public StickerStore stickerStore(){return stickerStore;}
    public boolean canAddSticker(){return stickers.items.size()<StickerLayout.MAX;}
    /** Called on the UI thread after bounded, local document decoding. */
    public void addImportedSticker(StickerStore.Imported imported){
        StickerLayout.Item item=stickers.add(imported.id,imported.aspect,getWidth(),getHeight(),display,layout);
        if(item==null){stickerStore.delete(imported.id);imported.bitmap.recycle();Toast.makeText(getContext(),"No more room in this skin’s sticker collection",Toast.LENGTH_LONG).show();return;}
        stickerImages.put(item.id,imported.bitmap);persistStickers();
        startStickerEditing(stickers.items.size()-1);
        if(!item.visible)Toast.makeText(getContext(),"No free shell space. Move the sticker and tap SHOW.",Toast.LENGTH_LONG).show();
    }
    private void persist() {
        persistStickers();
        String p=prefix();
        prefs.edit().putString(p+"geometry_v2",layout.encode()).putString(p+"viewport",display.encode()).putBoolean(p+"snap",snap).putInt(p+"skin",skin)
            .putFloat(p+"opacity",opacity).putBoolean(p+"tint_set",tintSet)
            .putInt(p+"tint",customTint).putBoolean(p+"shell_set",shellSet).putInt(p+"shell",customShell).putBoolean(p+"accent_set",accentSet).putInt(p+"accent",customAccent).putBoolean(p+"transport_v1",true).apply();
    }

    /** Stop touch presses on pause, menu opening, rotation or focus loss. */
    public void clearInput() {
        if(overlay!=null){overlay.cancelRewindGesture();overlay.pointers.clear();overlay.quickPointers.clear();overlay.speedPointers.clear();}
        publishMask(0);
    }

    /** Keep the live transport strip in sync with the serialized native player. */
    public void setTransportState(int speed,boolean recording,int samples,boolean rewinding){
        if(transportSpeed!=speed||recordingRewind!=recording||rewindSamples!=samples||this.rewinding!=rewinding){
            transportSpeed=speed;recordingRewind=recording;rewindSamples=Math.max(0,samples);this.rewinding=rewinding;overlay.invalidate();
        }
    }
    public void clearGameInput(){if(overlay!=null)overlay.pointers.clear();publishMask(0);}

    private void publishMask(int value) {
        int m=ControlLayout.withoutOpposites(value);
        if(m!=currentMask) {
            currentMask=m;
            sink.accept(m);
            if(overlay!=null)overlay.invalidate();
        }
    }

    public boolean isEditing(){return editing||stickerEditing;}

    private void startEditing(){
        if(stickerEditing)finishEditing();clearInput();
        editing=true;
        overlay.dragPointer=-1;
        overlay.invalidate();
        Toast.makeText(getContext(),"Drag a control or screen; pinch or use − / + to resize. Done saves this orientation.",Toast.LENGTH_LONG).show();
    }
    public void finishEditing() {
        if(!editing&&!stickerEditing)return;
        if(stickerEditing){stickerEditing=false;overlay.stickerDrag=-1;overlay.stickerPinch=false;persistStickers();clearInput();overlay.invalidate();return;}
        overlay.dragPointer=-1;
        editing=false;
        persist();
        clearInput();
        overlay.invalidate();
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        int w=MeasureSpec.getSize(widthSpec),h=MeasureSpec.getSize(heightSpec);
        if(w<1||h<1){setMeasuredDimension(Math.max(0,w),Math.max(0,h));return;}
        boolean land=w>=h;
        if(initial||land!=landscape) {
            if(!initial){persist();clearInput();editing=false;stickerEditing=false;overlay.dragPointer=-1;overlay.stickerDrag=-1;}
            loadProfile(land);
            initial=false;
        }
        setMeasuredDimension(w,h);
        float sw=display.width(w,h),sh=display.height(w,h);
        float cx=display.centerX(w,h),cy=display.centerY(w,h);
        screenRect.set(cx-sw/2,cy-sh/2,cx+sw/2,cy+sh/2);
        screenL=Math.round(screenRect.left);screenT=Math.round(screenRect.top);
        screenR=Math.round(screenRect.right);screenB=Math.round(screenRect.bottom);
        screen.measure(MeasureSpec.makeMeasureSpec(Math.max(1,screenR-screenL),MeasureSpec.EXACTLY),
                       MeasureSpec.makeMeasureSpec(Math.max(1,screenB-screenT),MeasureSpec.EXACTLY));
        overlay.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
        screen.layout(screenL,screenT,screenR,screenB);
        overlay.layout(0,0,r-l,b-t);
    }

    @Override protected void onDetachedFromWindow(){clearInput();persist();super.onDetachedFromWindow();}
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus)clearInput();
    }

    /** Open a non-destructive settings menu. Position/size are separately saved per orientation. */
    public void showSettings(){
        clearInput();
        if(isEditing()){finishEditing();return;}
        final String[] options={
            "Edit layout ("+(landscape?"landscape":"portrait")+")",
            "Skin: "+SKIN_NAMES[skin],
            "Button opacity: "+Math.round(opacity*100)+"%",
            "Button tint"+(tintSet?" • custom":" • skin default"),
            "Reset layout and game screen",
            "Reset skin / appearance",
            "Show / hide individual controls",
            "Apply classic handheld layout and skin",
            "Restore layout before classic preset",
            "Shell colour"+(shellSet?" • custom":" • skin default"),
            "Accent colour"+(accentSet?" • custom":" • skin default"),
            "Personal stickers ("+stickers.items.size()+"/"+StickerLayout.MAX+")"
        };
        new AlertDialog.Builder(getContext()).setTitle("Touch controls")
            .setItems(options,(dialog,which)->{
                switch(which){
                    case 0:startEditing();break;
                    case 1:chooseSkin();break;
                    case 2:opacityDialog();break;
                    case 3:colourDialog(1);break;
                    case 9:colourDialog(0);break;
                    case 10:colourDialog(2);break;
                    case 11:stickerMenu();break;
                    case 4:
                        new AlertDialog.Builder(getContext()).setTitle("Reset this layout?")
                            .setMessage("Only this orientation’s game screen and control layout will reset.")
                            .setNegativeButton("Cancel",null).setPositiveButton("Reset",(d,n)->{if(classic())layout.classicDefaults();else layout.reset();display.reset();persist();requestLayout();overlay.invalidate();}).show();
                        break;
                    case 6:visibilityDialog();break;
                    case 7:new AlertDialog.Builder(getContext()).setTitle("Apply classic handheld layout?")
                            .setMessage("Use the original console-inspired positions and skin in this orientation. Your previous positions are retained for restoration; the game viewport is unchanged.")
                            .setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,n)->{
                                ControlLayout preset=new ControlLayout(landscape);preset.classicDefaults();
                                if(!layout.encode().equals(preset.encode()))prefs.edit().putString(prefix()+"before_classic_geometry",layout.encode()).apply();
                                layout.classicDefaults();applySkin(CLASSIC_DEFAULT);invalidate();overlay.invalidate();
                            }).show();break;
                    case 8:
                        if(layout.decode(prefs.getString(prefix()+"before_classic_geometry",null))){persist();invalidate();overlay.invalidate();}
                        else Toast.makeText(getContext(),"No pre-classic layout saved for this orientation.",Toast.LENGTH_SHORT).show();
                        break;
                    case 5:applySkin(skin);break;
                    default:break;
                }
            }).setNegativeButton("Close",null).show();
    }

    private void visibilityDialog(){
        String[] labels=ControlLayout.LABEL.clone();
        labels[ControlLayout.MENU]+=" (always available)";
        boolean[] values=layout.visible.clone();
        new AlertDialog.Builder(getContext()).setTitle("Visible controls")
            .setMultiChoiceItems(labels,values,(d,i,on)->{
                if(i==ControlLayout.MENU){((AlertDialog)d).getListView().setItemChecked(i,true);return;}
                layout.visible[i]=on;persist();invalidate();overlay.invalidate();
            }).setPositiveButton("Done",null).show();
    }

    private boolean classic(){return skin>=CLASSIC_DEFAULT;}
    private void applySkin(int index){
        persistStickers();skin=index;loadStickers();opacity=index==3?.52f:.96f;tintSet=false;shellSet=false;accentSet=false;
        setBackgroundColor(shellColour());
        persist();invalidate();overlay.invalidate();
    }

    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        if(classic())classicShell.shell(c,getWidth(),getHeight(),screenRect,layout,shellColour(),SkinColours.translucent(skin));
    }

    private void chooseSkin(){
        new AlertDialog.Builder(getContext()).setTitle("Original controller skins")
            .setSingleChoiceItems(SKIN_NAMES,skin,(d,index)->{
                applySkin(index);d.dismiss();
            }).setNegativeButton("Cancel",null).show();
    }

    private void opacityDialog(){
        final float before=opacity;
        LinearLayout box=new LinearLayout(getContext());box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18),dp(6),dp(18),dp(6));
        TextView desc=new TextView(getContext());
        desc.setText(Math.round(opacity*100)+"% (controls remain tappable)");
        SeekBar bar=new SeekBar(getContext());bar.setMax(84);bar.setProgress(Math.round(opacity*100)-16);
        box.addView(desc);box.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int progress,boolean fromUser){
                opacity=(16+progress)/100f;desc.setText((16+progress)+"% (controls remain tappable)");overlay.invalidate();
            }
        });
        AlertDialog dialog=new AlertDialog.Builder(getContext()).setTitle("Button opacity")
            .setView(box).setNegativeButton("Cancel",(d,n)->{opacity=before;overlay.invalidate();})
            .setPositiveButton("Save",(d,n)->persist()).create();
        dialog.setOnCancelListener(d->{opacity=before;overlay.invalidate();});
        dialog.show();
    }

    private void stickerMenu(){
        String[] entries=new String[2+stickers.items.size()];
        entries[0]="Add transparent PNG";entries[1]="Edit stickers";
        for(int i=0;i<stickers.items.size();i++)entries[i+2]="Sticker "+(i+1)+(stickers.items.get(i).visible?"":" (hidden)");
        new AlertDialog.Builder(getContext()).setTitle("Personal stickers")
            .setItems(entries,(d,n)->{
                if(n==0){
                    if(!canAddSticker()){Toast.makeText(getContext(),"This skin has eight stickers; delete one first.",Toast.LENGTH_LONG).show();return;}
                    if(quickAction!=null)quickAction.accept(StickerLayout.IMPORT);
                }else if(stickers.items.isEmpty())Toast.makeText(getContext(),"Add a PNG first.",Toast.LENGTH_SHORT).show();
                else startStickerEditing(n==1?0:n-2);
            }).setNegativeButton("Close",null).show();
    }
    private void startStickerEditing(int index){
        clearInput();editing=false;stickerEditing=true;selectedSticker=Math.max(0,Math.min(stickers.items.size()-1,index));
        overlay.stickerDrag=-1;overlay.stickerPinch=false;overlay.invalidate();
        Toast.makeText(getContext(),"Drag or pinch to edit stickers; NEXT selects another.",Toast.LENGTH_LONG).show();
    }
    private StickerLayout.Item selectedItem(){return selectedSticker>=0&&selectedSticker<stickers.items.size()?stickers.items.get(selectedSticker):null;}
    private void deleteSticker(){
        StickerLayout.Item item=selectedItem();if(item==null)return;
        new AlertDialog.Builder(getContext()).setTitle("Delete this sticker?")
            .setMessage("Removes only this local sticker copy. Your original PNG is unchanged.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,n)->{
                int index=stickers.items.indexOf(item);if(index<0)return;
                stickers.items.remove(index);stickerImages.remove(item.id);persistStickers();stickerStore.delete(item.id);
                selectedSticker=Math.min(index,stickers.items.size()-1);overlay.invalidate();if(stickers.items.isEmpty())finishEditing();
            }).show();
    }

    private int shellColour(){return shellSet?customShell:SKINS[skin][0];}
    private int accentColour(){return accentSet?customAccent:SKINS[skin][5];}
    private void colourDialog(int part){
        String[] names={"Shell colour","Button colour","Accent colour"};
        int initial=part==0?shellColour():part==1?(tintSet?customTint:SKINS[skin][1]):accentColour();
        LinearLayout group=new LinearLayout(getContext());group.setOrientation(LinearLayout.VERTICAL);group.setPadding(dp(18),dp(8),dp(18),dp(5));
        View swatch=new View(getContext());swatch.setBackgroundColor(initial);group.addView(swatch,new LinearLayout.LayoutParams(-1,dp(40)));
        EditText value=new EditText(getContext());value.setSingleLine(true);value.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        value.setText(String.format(Locale.ROOT,"#%06X",initial&0xffffff));group.addView(value);
        SeekBar[] sliders=new SeekBar[3];TextView[] numbers=new TextView[3];boolean[] syncing={false};
        String[] channels={"R","G","B"};
        for(int i=0;i<3;i++){
            LinearLayout row=new LinearLayout(getContext());row.setOrientation(LinearLayout.HORIZONTAL);
            TextView tag=new TextView(getContext());tag.setText(channels[i]);row.addView(tag,new LinearLayout.LayoutParams(dp(22),-2));
            SeekBar bar=new SeekBar(getContext());bar.setMax(255);bar.setProgress((initial>>(16-i*8))&255);sliders[i]=bar;
            row.addView(bar,new LinearLayout.LayoutParams(0,-2,1));
            TextView number=new TextView(getContext());number.setText(Integer.toString(bar.getProgress()));numbers[i]=number;row.addView(number,new LinearLayout.LayoutParams(dp(32),-2));
            group.addView(row,new LinearLayout.LayoutParams(-1,-2));
        }
        for(SeekBar bar:sliders)bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int progress,boolean user){
                if(syncing[0])return;syncing[0]=true;
                int color=0xff000000|(sliders[0].getProgress()<<16)|(sliders[1].getProgress()<<8)|sliders[2].getProgress();
                for(int i=0;i<3;i++)numbers[i].setText(Integer.toString(sliders[i].getProgress()));
                swatch.setBackgroundColor(color);value.setText(String.format(Locale.ROOT,"#%06X",color&0xffffff));syncing[0]=false;
            }
        });
        value.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                if(syncing[0]||!s.toString().trim().matches("#?[0-9a-fA-F]{6}"))return;
                syncing[0]=true;int color=SkinColours.parseRgb(s.toString());swatch.setBackgroundColor(color);
                for(int i=0;i<3;i++){int n=(color>>(16-i*8))&255;sliders[i].setProgress(n);numbers[i].setText(Integer.toString(n));}
                syncing[0]=false;
            }
            public void afterTextChanged(android.text.Editable e){}
        });
        android.widget.ScrollView scroll=new android.widget.ScrollView(getContext());scroll.addView(group);
        AlertDialog d=new AlertDialog.Builder(getContext()).setTitle(names[part])
            .setMessage("Use the RGB sliders or enter a six-digit hex colour. Only this part of the current orientation changes.")
            .setView(scroll).setNegativeButton("Cancel",null)
            .setNeutralButton("Skin default",(x,n)->{setCustomColour(part,0,false);})
            .setPositiveButton("Apply",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            String entered=value.getText().toString().trim();
            if(!entered.matches("#?[0-9a-fA-F]{6}")){value.setError("Use exactly six hex digits");return;}
            setCustomColour(part,SkinColours.parseRgb(entered),true);d.dismiss();
        }));d.show();
    }
    private void setCustomColour(int part,int color,boolean use){
        if(part==0){shellSet=use;customShell=color;setBackgroundColor(shellColour());}
        else if(part==1){tintSet=use;customTint=color;}
        else{accentSet=use;customAccent=color;}
        persist();invalidate();overlay.invalidate();
    }

    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private static int mix(int a,int b,float t) {
        return Color.rgb(Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*t),
            Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*t),
            Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*t));
    }
    private int controlColor(int c){
        return (Math.round(opacity*255)<<24)|(c&0xffffff);
    }

    private final class Overlay extends View {
        final SparseIntArray pointers=new SparseIntArray(), quickPointers=new SparseIntArray(), speedPointers=new SparseIntArray();
        int rewindPointer=-1;
        boolean holdStarted;
        final Runnable holdRewind=()->{if(rewindPointer>=0&&!editing){holdStarted=true;if(quickAction!=null)quickAction.accept(TransportControls.REWIND_HOLD_START);}};
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG), stickerPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final RectF[] stickerTools={new RectF(),new RectF(),new RectF(),new RectF(),new RectF(),new RectF(),new RectF()};
        int stickerDrag=-1;boolean stickerPinch;float stickerOffsetX,stickerOffsetY,stickerPinchStart,stickerPinchSize;
        final RectF box=new RectF(), minus=new RectF(), plus=new RectF(), done=new RectF(), selectScreen=new RectF(), hide=new RectF(), snapButton=new RectF();
        final Path cross=new Path();
        int dragPointer=-1;
        float dragOffsetX,dragOffsetY,pinchStart,pinchScale;
        private boolean pinching;

        Overlay(Context ctx){
            super(ctx);
            setFocusable(false);
            setClickable(true);
            setContentDescription("On-screen GBA controls. Use the Controls menu to customise.");
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w=getWidth(),h=getHeight();
            if(w<1||h<1)return;
            drawStickers(c,w,h);
            if(editing){
                // Indicate the fixed game-screen area while editing. Buttons may be
                // deliberately dragged above it to create an overlay layout.
                p.setShader(null);
                p.setColor(0x3344a8c9);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1));
                for(int i=1;i<20;i++){float gx=w*i/20,gy=h*i/20;c.drawLine(gx,0,gx,h,p);c.drawLine(0,gy,w,gy,p);}
                p.setColor(selected==SCREEN?0xff5be8ff:0x8833dcff);p.setStrokeWidth(dp(2));
                c.drawRect(screenRect,p);p.setStyle(Paint.Style.FILL);
            }
            for(int i=0;i<ControlLayout.COUNT;i++)if(editing||layout.visible[i])drawControl(c,i,w,h);
            if(editing)drawEditor(c,w,h);
            if(stickerEditing)drawStickerEditor(c,w,h);
        }

        private void drawStickers(Canvas c,float w,float h){
            RectF dst=new RectF();
            for(int i=0;i<stickers.items.size();i++){
                StickerLayout.Item item=stickers.items.get(i);Bitmap bitmap=stickerImages.get(item.id);
                if(bitmap==null||(!item.visible&&!stickerEditing))continue;
                float x=item.cx(w,h),y=item.cy(w,h),halfW=item.width(w,h)/2,halfH=item.height(w,h)/2;
                c.save();c.translate(x,y);c.rotate(item.rotation);dst.set(-halfW,-halfH,halfW,halfH);
                stickerPaint.setAlpha(item.visible?255:90);c.drawBitmap(bitmap,null,dst,stickerPaint);c.restore();
            }
        }
        private void drawStickerEditor(Canvas c,float w,float h){
            StickerLayout.Item item=selectedItem();
            if(item!=null){
                p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));p.setColor(0xff5be8ff);
                c.drawRect(item.cx(w,h)-item.halfW(w,h),item.cy(w,h)-item.halfH(w,h),item.cx(w,h)+item.halfW(w,h),item.cy(w,h)+item.halfH(w,h),p);p.setStyle(Paint.Style.FILL);
            }
            float gap=dp(3),chip=Math.min(dp(66),(w-gap*6)/7),base=(w-chip*7-gap*6)/2,top=dp(4),height=dp(40);
            String[] labels={"NEXT","−","+","ROTATE",item!=null&&!item.visible?"SHOW":"HIDE","DELETE","DONE"};
            for(int i=0;i<stickerTools.length;i++){
                stickerTools[i].set(base+i*(chip+gap),top,base+i*(chip+gap)+chip,top+height);
                toolbarChip(c,stickerTools[i],labels[i]);
            }
        }
        private void resizeSticker(float size){
            StickerLayout.Item item=selectedItem();if(item!=null){item.resize(size,getWidth(),getHeight());invalidate();}
        }
        private boolean stickerTouch(MotionEvent e){
            int action=e.getActionMasked(),index=e.getActionIndex();StickerLayout.Item item=selectedItem();
            if(action==MotionEvent.ACTION_DOWN){
                stickerPinch=false;float x=e.getX(),y=e.getY();
                for(int n=0;n<stickerTools.length;n++)if(stickerTools[n].contains(x,y)){
                    if(n==0&&!stickers.items.isEmpty())selectedSticker=(selectedSticker+1)%stickers.items.size();
                    else if(n==1&&item!=null)resizeSticker(item.size-.02f);
                    else if(n==2&&item!=null)resizeSticker(item.size+.02f);
                    else if(n==3&&item!=null)item.turn(getWidth(),getHeight());
                    else if(n==4&&item!=null)item.visible=!item.visible;
                    else if(n==5)deleteSticker();
                    else if(n==6)finishEditing();
                    persistStickers();invalidate();return true;
                }
                int found=stickers.find(x,y,getWidth(),getHeight(),true);
                if(found<0)return true;
                selectedSticker=found;item=selectedItem();stickerDrag=e.getPointerId(index);
                stickerOffsetX=item.cx(getWidth(),getHeight())-x;stickerOffsetY=item.cy(getWidth(),getHeight())-y;invalidate();
            }else if(action==MotionEvent.ACTION_POINTER_DOWN&&e.getPointerCount()==2&&stickerDrag>=0&&item!=null){
                stickerPinchStart=distance(e);stickerPinchSize=item.size;stickerPinch=stickerPinchStart>1;
            }else if(action==MotionEvent.ACTION_MOVE&&item!=null){
                if(stickerPinch&&e.getPointerCount()>=2)resizeSticker(stickerPinchSize*distance(e)/stickerPinchStart);
                else if(stickerDrag>=0){
                    int pi=e.findPointerIndex(stickerDrag);
                    if(pi>=0){item.move(e.getX(pi)+stickerOffsetX,e.getY(pi)+stickerOffsetY,getWidth(),getHeight());invalidate();}
                }
            }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_UP){
                stickerDrag=-1;stickerPinch=false;persistStickers();
            }
            return true;
        }

        private void drawControl(Canvas c,int i,float w,float h){
            float x=layout.centerX(i,w,h),y=layout.centerY(i,w,h);
            float hx=layout.halfW(i,w,h),hy=layout.halfH(i,w,h);
            box.set(x-hx,y-hy,x+hx,y+hy);
            boolean down=i==ControlLayout.DPAD?(currentMask&240)!=0:(currentMask&ControlLayout.BIT[i])!=0;
            int[] palette=SKINS[skin].clone();
            palette[5]=accentColour();
            int top=tintSet?customTint:palette[1];
            int bottom=tintSet?mix(customTint,Color.BLACK,.48f):palette[2];
            if(tintSet)palette[4]=SkinColours.legibleText(top);
            if(down){top=mix(top,palette[5],.56f);bottom=mix(bottom,palette[5],.35f);}
            p.setStyle(Paint.Style.FILL);p.setShader(null);
            p.setColor(((Math.round(opacity*95))<<24));
            float round=(i==ControlLayout.A||i==ControlLayout.B)?hx:hy*.48f;
            if(i==ControlLayout.SPEED||i==ControlLayout.REWIND){
                drawTransport(c,i,x,y,hx,hy,palette);
            }else if(classic()){
                classicShell.key(c,i,x,y,hx,hy,top,bottom,palette[3],palette[4],palette[5],SkinColours.legibleText(shellColour()),opacity,currentMask);
            }else if(i==ControlLayout.DPAD){
                // Round base and inset cross. The base is also a wide touch target.
                c.drawCircle(x,y,hx*.94f,p);
                p.setColor(controlColor(bottom));c.drawCircle(x,y,hx*.91f,p);
                p.setColor(Color.WHITE);p.setShader(new LinearGradient(x,y-hy,x,y+hy,controlColor(top),controlColor(bottom),Shader.TileMode.CLAMP));
                float arm=hx*.34f,lim=hx*.9f;
                cross.reset();cross.moveTo(x-arm,y-lim);cross.lineTo(x+arm,y-lim);
                cross.lineTo(x+arm,y-arm);cross.lineTo(x+lim,y-arm);cross.lineTo(x+lim,y+arm);
                cross.lineTo(x+arm,y+arm);cross.lineTo(x+arm,y+lim);cross.lineTo(x-arm,y+lim);
                cross.lineTo(x-arm,y+arm);cross.lineTo(x-lim,y+arm);cross.lineTo(x-lim,y-arm);cross.lineTo(x-arm,y-arm);cross.close();
                c.drawPath(cross,p);p.setShader(null);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,dp(1.2f)));p.setColor(controlColor(palette[3]));c.drawPath(cross,p);p.setStyle(Paint.Style.FILL);
                c.drawCircle(x,y,hx*.095f,p);
                float label=hx*.24f;
                arrow(c,"▲",x,y-hy*.59f,label,ControlLayout.UP,palette);
                arrow(c,"▼",x,y+hy*.59f,label,ControlLayout.DOWN,palette);
                arrow(c,"◀",x-hx*.59f,y,label,ControlLayout.LEFT,palette);
                arrow(c,"▶",x+hx*.59f,y,label,ControlLayout.RIGHT,palette);
            }else{
                c.save();c.translate(0,Math.max(1,dp(2)));c.drawRoundRect(box,round,round,p);c.restore();
                p.setColor(Color.WHITE);p.setShader(new LinearGradient(x,y-hy,x,y+hy,controlColor(top),controlColor(bottom),Shader.TileMode.CLAMP));
                c.drawRoundRect(box,round,round,p);p.setShader(null);
                p.setStrokeWidth(Math.max(1,dp(1.1f)));p.setStyle(Paint.Style.STROKE);p.setColor(controlColor(palette[3]));
                c.drawRoundRect(box,round,round,p);p.setStyle(Paint.Style.FILL);
                String name=ControlLayout.LABEL[i];
                p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(Math.min(hy*1.1f,hx*(name.length()>2?1.5f/name.length(): .93f)));
                p.setColor(controlColor(palette[4]));
                c.drawText(name,x,y-(p.ascent()+p.descent())/2,p);
            }
            if(editing&&!layout.visible[i]){
                p.setColor(0xbb172031);c.drawRoundRect(box,dp(6),dp(6),p);
                p.setColor(0xffecf4ff);p.setTextSize(Math.max(dp(9),hy*.60f));c.drawText("hidden",x,y-(p.ascent()+p.descent())/2,p);
            }
            if(editing&&i==selected){
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(3));p.setColor(0xff5be8ff);
                c.drawRoundRect(box,dp(8),dp(8),p);p.setStyle(Paint.Style.FILL);
            }
        }

        private void drawTransport(Canvas c,int i,float x,float y,float hx,float hy,int[] palette){
            float xx=hx*.99f, yy=hy*.99f, radius=yy*.53f;
            p.setShader(null);p.setColor(transportAlpha(0xde131923));c.drawRoundRect(x-xx,y-yy,x+xx,y+yy,radius,radius,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,hy*.045f));p.setColor(transportAlpha(0xca73829e));
            c.drawRoundRect(x-xx,y-yy,x+xx,y+yy,radius,radius,p);p.setStyle(Paint.Style.FILL);
            if(i==ControlLayout.SPEED){
                float edge=xx/3f;
                p.setColor(transportAlpha(0x77717f99));p.setStrokeWidth(Math.max(1,hy*.035f));
                c.drawLine(x-edge,y-yy*.69f,x-edge,y+yy*.69f,p);
                c.drawLine(x+edge,y-yy*.69f,x+edge,y+yy*.69f,p);
                transportText(c,"−",x-2*edge,y,Math.min(hy,edge*.9f),transportSpeed==1?0xff8791a3:0xfff0f5ff);
                transportText(c,TransportControls.speedLabel(transportSpeed),x,y,Math.min(hy*.91f,edge*.78f),transportSpeed==1?0xfff0f5ff:SkinColours.onDark(accentColour()));
                transportText(c,"+",x+2*edge,y,Math.min(hy,edge*.9f),transportSpeed==0?0xff8791a3:0xfff0f5ff);
            }else{
                int accent=rewinding?0xffffd493:recordingRewind?SkinColours.onDark(accentColour()):0xffe4e9f3;
                if(recordingRewind){
                    p.setColor(transportAlpha(0x77717f99));p.setStrokeWidth(Math.max(1,hy*.035f));c.drawLine(x,y-yy*.68f,x,y+yy*.68f,p);
                    String action=rewinding?"↶":"↶ 3s",history=TransportControls.historyTime(rewindSamples);
                    transportText(c,action,x-xx*.50f,y-yy*.25f,Math.min(yy*.92f,xx*.9f/action.length()),accent);
                    transportText(c,history,x+xx*.50f,y-yy*.25f,Math.min(yy*.92f,xx*.9f/history.length()),accent);
                    transportText(c,rewinding?"ACTIVE":"HOLD",x-xx*.50f,y+yy*.47f,Math.min(yy*.50f,xx*.17f),0xffb9c4d6);
                    transportText(c,"BUFFER",x+xx*.50f,y+yy*.47f,Math.min(yy*.50f,xx*.15f),0xffb9c4d6);
                }else{
                    transportText(c,"↶ ENABLE",x,y-yy*.25f,Math.min(yy*.76f,xx*.23f),accent);
                    transportText(c,"REWIND OFF",x,y+yy*.44f,Math.min(yy*.47f,xx*.15f),0xffb9c4d6);
                }
            }
        }
        private void transportText(Canvas c,String text,float x,float y,float size,int color){
            p.setShader(null);p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);p.setTextSize(Math.max(1,size));p.setTextAlign(Paint.Align.CENTER);
            p.setColor(transportAlpha(color));c.drawText(text,x,y-(p.ascent()+p.descent())/2,p);
        }
        private int transportAlpha(int color){return (Math.round((color>>>24)*opacity)<<24)|(color&0xffffff);}
        private void cancelRewindGesture(){
            removeCallbacks(holdRewind);
            if(rewindPointer>=0){rewindPointer=-1;}
            if(holdStarted){holdStarted=false;if(quickAction!=null)quickAction.accept(TransportControls.REWIND_HOLD_END);}
        }
        private int speedPart(float x){
            return TransportControls.speedAction(x,layout.centerX(ControlLayout.SPEED,getWidth(),getHeight()),layout.halfW(ControlLayout.SPEED,getWidth(),getHeight()));
        }

        private void arrow(Canvas c,String text,float x,float y,float size,int bit,int[] palette){
            p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);
            p.setColor(controlColor((currentMask&bit)!=0?palette[5]:palette[4]));
            c.drawText(text,x,y-(p.ascent()+p.descent())/2,p);
        }

        private void drawEditor(Canvas c,float w,float h){
            float gap=dp(3),chip=Math.min(dp(58),(w-gap*5)/6),top=dp(4),height=dp(40);
            float full=chip*6+gap*5,base=(w-full)/2;
            RectF[] rects={selectScreen,minus,plus,hide,snapButton,done};
            String[] labels={"SCREEN","−","+",selected==SCREEN?"—":selected==ControlLayout.MENU?"LOCK":layout.visible[selected]?"HIDE":"SHOW",snap?"SNAP ON":"SNAP OFF","DONE"};
            for(int i=0;i<rects.length;i++){
                rects[i].set(base+i*(chip+gap),top,base+i*(chip+gap)+chip,top+height);
                toolbarChip(c,rects[i],labels[i]);
            }
            p.setShader(null);p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(dp(11));p.setColor(0xff102a34);
            String caption=(selected==SCREEN?"Game screen":ControlLayout.LABEL[selected])+" • drag / pinch / resize";
            float width=p.measureText(caption)+dp(10),cy=top+height+dp(16);
            box.set(w/2-width/2,cy-dp(11),w/2+width/2,cy+dp(5));
            p.setColor(0xccd7f6ff);c.drawRoundRect(box,dp(5),dp(5),p);
            p.setColor(0xff102a34);c.drawText(caption,w/2,cy,p);
        }

        private void toolbarChip(Canvas c,RectF rect,String text){
            p.setColor(0xee1c3141);p.setShader(null);c.drawRoundRect(rect,dp(7),dp(7),p);
            p.setColor(0xfff4fbff);p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(Math.min(dp(text.length()>2?11:21),rect.width()/(text.length()*.62f)));
            c.drawText(text,rect.centerX(),rect.centerY()-(p.ascent()+p.descent())/2,p);
        }

        @Override public boolean onTouchEvent(MotionEvent event){
            return stickerEditing?stickerTouch(event):editing?editTouch(event):playTouch(event);
        }

        private boolean playTouch(MotionEvent e){
            int action=e.getActionMasked(),index=e.getActionIndex(),fired=-1;
            if(action==MotionEvent.ACTION_CANCEL){clearInput();return true;}
            if(action==MotionEvent.ACTION_DOWN){clearInput();}
            if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN){
                int id=e.getPointerId(index),pick=layout.find(e.getX(index),e.getY(index),getWidth(),getHeight());
                if(pick>=ControlLayout.GAME_COUNT){
                    quickPointers.put(id,pick);
                    if(pick==ControlLayout.SPEED)speedPointers.put(id,speedPart(e.getX(index)));
                    if(pick==ControlLayout.REWIND&&rewindPointer<0){
                        rewindPointer=id;holdStarted=false;postDelayed(holdRewind,TransportControls.HOLD_MS);
                    }
                }
            }
            if(action==MotionEvent.ACTION_MOVE&&rewindPointer>=0){
                int pi=e.findPointerIndex(rewindPointer);
                if(pi<0||layout.find(e.getX(pi),e.getY(pi),getWidth(),getHeight())!=ControlLayout.REWIND)cancelRewindGesture();
            }
            boolean up=action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP;
            if(up){
                int id=e.getPointerId(index),start=quickPointers.get(id,-1);
                boolean same=start>=0&&layout.find(e.getX(index),e.getY(index),getWidth(),getHeight())==start;
                if(start==ControlLayout.REWIND){
                    if(id==rewindPointer){
                        boolean held=holdStarted;cancelRewindGesture();
                        if(same&&!held)fired=ControlLayout.REWIND;
                    }
                }else if(start==ControlLayout.SPEED){
                    int part=speedPart(e.getX(index));
                    if(same&&speedPointers.get(id,-1)==part)fired=part;
                }else if(same)fired=start;
                pointers.delete(id);quickPointers.delete(id);speedPointers.delete(id);
            }
            for(int i=0;i<e.getPointerCount();i++){
                if(up&&i==index)continue;
                int id=e.getPointerId(i);
                if(!rewinding&&quickPointers.get(id,-1)<0)pointers.put(id,layout.inputAt(e.getX(i),e.getY(i),getWidth(),getHeight()));
            }
            int out=0;for(int i=0;i<pointers.size();i++)out|=pointers.valueAt(i);
            if(action==MotionEvent.ACTION_UP){pointers.clear();quickPointers.clear();speedPointers.clear();out=0;}
            publishMask(rewinding?0:out);
            if(fired>=0&&quickAction!=null&&!rewinding){clearInput();quickAction.accept(fired);}
            return true;
        }
        private float quantize(float p,float total){return snap?Math.round(p/total*20f)*total/20f:p;}
        private float selectedSize(){return selected==SCREEN?display.scale:layout.size[selected];}
        private void resizeSelected(float value){
            if(selected==SCREEN){display.resize(value,getWidth(),getHeight());requestLayout();}
            else layout.resize(selected,value,getWidth(),getHeight());
            PlayerControls.this.invalidate();invalidate();
        }
        private float distance(MotionEvent e){return (float)Math.hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1));}
        private boolean editTouch(MotionEvent e){
            int action=e.getActionMasked(),index=e.getActionIndex();
            if(action==MotionEvent.ACTION_DOWN){
                float x=e.getX(),y=e.getY();pinching=false;
                if(done.contains(x,y)){finishEditing();return true;}
                if(selectScreen.contains(x,y)){selected=SCREEN;invalidate();return true;}
                if(snapButton.contains(x,y)){snap=!snap;persist();invalidate();return true;}
                if(hide.contains(x,y)){
                    if(selected>=0&&selected!=ControlLayout.MENU)layout.visible[selected]=!layout.visible[selected];
                    persist();invalidate();return true;
                }
                if(minus.contains(x,y)||plus.contains(x,y)){
                    resizeSelected(selectedSize()+(plus.contains(x,y)?1:-1)*(selected==SCREEN?.05f:.022f));
                    persist();return true;
                }
                int pick=layout.find(x,y,getWidth(),getHeight(),true);
                if(pick<0&&!screenRect.contains(x,y))return true;
                selected=pick;dragPointer=e.getPointerId(index);
                dragOffsetX=(selected==SCREEN?display.centerX(getWidth(),getHeight()):layout.centerX(pick,getWidth(),getHeight()))-x;
                dragOffsetY=(selected==SCREEN?display.centerY(getWidth(),getHeight()):layout.centerY(pick,getWidth(),getHeight()))-y;
                invalidate();
            }else if(action==MotionEvent.ACTION_POINTER_DOWN&&e.getPointerCount()==2&&dragPointer>=0){
                pinchStart=distance(e);pinchScale=selectedSize();pinching=pinchStart>1;
            }else if(action==MotionEvent.ACTION_MOVE&&pinching&&e.getPointerCount()>=2){
                resizeSelected(pinchScale*distance(e)/pinchStart);
            }else if(action==MotionEvent.ACTION_MOVE&&dragPointer>=0){
                int pointer=e.findPointerIndex(dragPointer);
                if(pointer>=0){
                    float x=quantize(e.getX(pointer)+dragOffsetX,getWidth()),y=quantize(e.getY(pointer)+dragOffsetY,getHeight());
                    if(selected==SCREEN){display.move(x,y,getWidth(),getHeight());requestLayout();}
                    else layout.move(selected,x,y,getWidth(),getHeight());
                    PlayerControls.this.invalidate();invalidate();
                }
            }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_UP){
                if(pinching||dragPointer>=0){dragPointer=-1;pinching=false;persist();}
            }
            return true;
        }
    }
}
