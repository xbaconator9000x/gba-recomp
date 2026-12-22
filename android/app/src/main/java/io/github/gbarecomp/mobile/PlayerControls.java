package io.github.gbarecomp.mobile;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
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
    private static final String[] SKIN_NAMES={"Charcoal", "Mint handheld", "Retro sand", "Transparent violet", "Classic Indigo", "Classic Graphite", "Classic Jade"};
    private static final int[][] SKINS={
        // body, key top, key bottom, outline, text, active/accent
        {0xff172031,0xff64738c,0xff34435a,0xffa9b7cc,0xfff5f7ff,0xff72ccff},
        {0xff294c44,0xff8cbda7,0xff497c67,0xffbddece,0xff102e26,0xffd5fba8},
        {0xffd6cab5,0xffc6b89e,0xff947e67,0xfff4e9d5,0xff392a25,0xffa74c61},
        {0xff201c33,0xff8779ad,0xff55486f,0xffc8bbe9,0xfff7efff,0xffeb99ff},
        {0xff514982,0xff77778c,0xff292b3d,0xff181926,0xfff1edf9,0xffb8b2f3},
        {0xff39444d,0xff777e84,0xff242a30,0xff141a1e,0xffeef3f4,0xffb3d6e3},
        {0xff386b64,0xff8da49a,0xff263f3c,0xff14312c,0xffe9f7ef,0xffc2e5bc},
    };
    private final SharedPreferences prefs;
    private final IntConsumer sink, quickAction;
    private static final int SCREEN=-1;
    private final View screen;
    private final Overlay overlay;
    private final RectF screenRect=new RectF();
    private final ClassicShell classicShell=new ClassicShell();
    private ControlLayout layout;
    private DisplayLayout display;
    private boolean snap=true;
    private int skin, customTint, selected=ControlLayout.DPAD;
    private boolean tintSet, editing, initial=true;
    private float opacity=1f;
    private boolean landscape=true;
    private int currentMask;
    private int screenL,screenT,screenR,screenB;

    public PlayerControls(Context context, View gameScreen, IntConsumer touchMaskSink, IntConsumer quickActionSink) {
        super(context);
        if(gameScreen==null||touchMaskSink==null)throw new IllegalArgumentException("Screen and mask sink required");
        prefs=context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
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
        opacity=ControlLayout.clamp(prefs.getFloat(p+"opacity",skin==3?.52f:.96f),.16f,1f);
        tintSet=prefs.getBoolean(p+"tint_set",false);
        customTint=prefs.getInt(p+"tint",0xff56b29b)|0xff000000;
        selected=ControlLayout.DPAD;
        setBackgroundColor(SKINS[skin][0]);
        overlay.invalidate();
    }

    private void persist() {
        String p=prefix();
        prefs.edit().putString(p+"geometry_v2",layout.encode()).putString(p+"viewport",display.encode()).putBoolean(p+"snap",snap).putInt(p+"skin",skin)
            .putFloat(p+"opacity",opacity).putBoolean(p+"tint_set",tintSet)
            .putInt(p+"tint",customTint).apply();
    }

    /** Stop touch presses on pause, menu opening, rotation or focus loss. */
    public void clearInput() {
        if(overlay!=null){overlay.pointers.clear();overlay.quickPointers.clear();}
        publishMask(0);
    }

    private void publishMask(int value) {
        int m=ControlLayout.withoutOpposites(value);
        if(m!=currentMask) {
            currentMask=m;
            sink.accept(m);
            if(overlay!=null)overlay.invalidate();
        }
    }

    public boolean isEditing(){return editing;}

    private void startEditing(){
        clearInput();
        editing=true;
        overlay.dragPointer=-1;
        overlay.invalidate();
        Toast.makeText(getContext(),"Drag a control or screen; pinch or use − / + to resize. Done saves this orientation.",Toast.LENGTH_LONG).show();
    }
    public void finishEditing() {
        if(!editing)return;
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
            if(!initial){persist();clearInput();editing=false;overlay.dragPointer=-1;}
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
        if(editing){finishEditing();return;}
        final String[] options={
            "Edit layout ("+(landscape?"landscape":"portrait")+")",
            "Skin: "+SKIN_NAMES[skin],
            "Button opacity: "+Math.round(opacity*100)+"%",
            "Button tint"+(tintSet?" • custom":" • skin default"),
            "Reset layout and game screen",
            "Reset skin / appearance",
            "Show / hide individual controls",
            "Apply classic handheld layout and skin",
            "Restore layout before classic preset"
        };
        new AlertDialog.Builder(getContext()).setTitle("Touch controls")
            .setItems(options,(dialog,which)->{
                switch(which){
                    case 0:startEditing();break;
                    case 1:chooseSkin();break;
                    case 2:opacityDialog();break;
                    case 3:tintDialog();break;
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
                    case 5:skin=CLASSIC_DEFAULT;opacity=.96f;tintSet=false;setBackgroundColor(SKINS[skin][0]);persist();invalidate();overlay.invalidate();break;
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
        skin=index;opacity=index==3?.52f:.96f;tintSet=false;
        setBackgroundColor(SKINS[skin][0]);
        persist();invalidate();overlay.invalidate();
    }

    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        if(classic())classicShell.shell(c,getWidth(),getHeight(),screenRect,layout,SKINS[skin][0]);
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

    private void tintDialog(){
        EditText value=new EditText(getContext());
        value.setSingleLine(true);value.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        value.setText(String.format(Locale.ROOT,"#%06X",(tintSet?customTint:SKINS[skin][1])&0xffffff));
        AlertDialog d=new AlertDialog.Builder(getContext()).setTitle("Custom button colour")
            .setMessage("Enter a hex RGB colour; e.g. #56B29B.")
            .setView(value).setNegativeButton("Cancel",null)
            .setNeutralButton("Skin default",(x,n)->{tintSet=false;persist();overlay.invalidate();})
            .setPositiveButton("Apply",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            String s=value.getText().toString().trim();
            if(!s.matches("#?[0-9a-fA-F]{6}")){value.setError("Use exactly six hex digits");return;}
            if(!s.startsWith("#"))s="#"+s;
            customTint=Color.parseColor(s)|0xff000000;
            tintSet=true;persist();overlay.invalidate();d.dismiss();
        }));
        d.show();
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
        final SparseIntArray pointers=new SparseIntArray(), quickPointers=new SparseIntArray();
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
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
        }

        private void drawControl(Canvas c,int i,float w,float h){
            float x=layout.centerX(i,w,h),y=layout.centerY(i,w,h);
            float hx=layout.halfW(i,w,h),hy=layout.halfH(i,w,h);
            box.set(x-hx,y-hy,x+hx,y+hy);
            boolean down=i==ControlLayout.DPAD?(currentMask&240)!=0:(currentMask&ControlLayout.BIT[i])!=0;
            int[] palette=SKINS[skin];
            int top=tintSet?mix(palette[1],customTint,.72f):palette[1];
            int bottom=tintSet?mix(palette[2],customTint,.52f):palette[2];
            if(down){top=mix(top,palette[5],.56f);bottom=mix(bottom,palette[5],.35f);}
            p.setStyle(Paint.Style.FILL);p.setShader(null);
            p.setColor(((Math.round(opacity*95))<<24));
            float round=(i==ControlLayout.A||i==ControlLayout.B)?hx:hy*.48f;
            if(classic()){
                classicShell.key(c,i,x,y,hx,hy,top,bottom,palette[3],palette[4],palette[5],opacity,currentMask);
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
            return editing?editTouch(event):playTouch(event);
        }

        private boolean playTouch(MotionEvent e){
            int action=e.getActionMasked(),index=e.getActionIndex(),fired=-1;
            if(action==MotionEvent.ACTION_CANCEL){pointers.clear();quickPointers.clear();publishMask(0);return true;}
            if(action==MotionEvent.ACTION_DOWN){pointers.clear();quickPointers.clear();}
            if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN){
                int pick=layout.find(e.getX(index),e.getY(index),getWidth(),getHeight());
                if(pick>=ControlLayout.GAME_COUNT)quickPointers.put(e.getPointerId(index),pick);
            }
            boolean up=action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP;
            if(up){
                int id=e.getPointerId(index),start=quickPointers.get(id,-1);
                if(start>=0&&layout.find(e.getX(index),e.getY(index),getWidth(),getHeight())==start)fired=start;
                pointers.delete(id);quickPointers.delete(id);
            }
            for(int i=0;i<e.getPointerCount();i++){
                if(up&&i==index)continue;
                int id=e.getPointerId(i);
                if(quickPointers.get(id,-1)<0)pointers.put(id,layout.inputAt(e.getX(i),e.getY(i),getWidth(),getHeight()));
            }
            int out=0;for(int i=0;i<pointers.size();i++)out|=pointers.valueAt(i);
            if(action==MotionEvent.ACTION_UP){pointers.clear();quickPointers.clear();out=0;}
            publishMask(out);
            if(fired>=0&&quickAction!=null){clearInput();quickAction.accept(fired);}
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
