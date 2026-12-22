package io.github.gbarecomp.mobile;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/** Original procedural handheld shell; no external images, logos or font assets. */
final class ClassicShell {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r=new RectF();
    private final Path mark=new Path();

    private static int mix(int a,int b,float f){
        return Color.rgb(Math.round(Color.red(a)+(Color.red(b)-Color.red(a))*f),
            Math.round(Color.green(a)+(Color.green(b)-Color.green(a))*f),
            Math.round(Color.blue(a)+(Color.blue(b)-Color.blue(a))*f));
    }
    private static int alpha(int color,float a){return (Math.round(255*ControlLayout.clamp(a,0,1))<<24)|(color&0xffffff);}
    private void fill(int color){p.setShader(null);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);p.setColor(color);}
    private void stroke(int color,float width){fill(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);}
    private void gradient(float left,float top,float right,float bottom,int a,int b){
        fill(Color.WHITE);p.setShader(new LinearGradient(left,top,right,bottom,a,b,Shader.TileMode.CLAMP));
    }
    private void rect(Canvas c,float left,float top,float right,float bottom,float round){
        r.set(left,top,right,bottom);c.drawRoundRect(r,round,round,p);
    }
    void shell(Canvas c,float w,float h,RectF viewport,ControlLayout layout,int body,boolean translucent){
        if(w<=0||h<=0)return;
        float s=Math.min(w,h);
        c.drawColor(mix(body,Color.BLACK,.52f));
        gradient(0,0,0,h,mix(body,Color.WHITE,.19f),mix(body,Color.BLACK,.19f));
        rect(c,0,0,w,h,s*.075f);
        stroke(mix(body,Color.WHITE,.32f),Math.max(1,s*.0026f));
        rect(c,s*.009f,s*.009f,w-s*.009f,h-s*.009f,s*.066f);
        stroke(mix(body,Color.BLACK,.31f),Math.max(1,s*.004f));
        rect(c,s*.017f,s*.017f,w-s*.017f,h-s*.017f,s*.059f);
        if(translucent){
            // Suggest coloured transparent plastic using abstract moulding and
            // circuit traces behind the game and controls, not a real circuit board.
            float step=s*.095f;
            p.setStrokeCap(Paint.Cap.ROUND);
            for(int side=0;side<2;side++){
                float x=side==0?s*.04f:w-s*.04f,sign=side==0?1:-1;
                for(int j=0;j<8;j++){
                    float y=h*.12f+j*h*.105f;
                    stroke(alpha(mix(body,Color.WHITE,.67f),.18f),Math.max(1,s*.002f));
                    c.drawLine(x,y,x+sign*step,y,p);c.drawLine(x+sign*step,y,x+sign*step*1.30f,y+s*.022f,p);
                    fill(alpha(mix(body,Color.BLACK,.55f),.25f));c.drawCircle(x+sign*step*1.30f,y+s*.022f,s*.010f,p);
                }
            }
        }
        // Screen bezel is entirely behind the game child. Never mask a game pixel.
        float bezel=s*.019f;
        fill(mix(body,Color.BLACK,.73f));
        rect(c,viewport.left-bezel,viewport.top-bezel,viewport.right+bezel,viewport.bottom+bezel,s*.018f);
        stroke(mix(body,Color.BLACK,.37f),Math.max(1,s*.003f));
        rect(c,viewport.left-bezel*1.15f,viewport.top-bezel*1.15f,viewport.right+bezel*1.15f,viewport.bottom+bezel*1.15f,s*.023f);
        // Small sculpted grill, below the B button. Skip if an edited control
        // or display occupies its area; never interfere with touch input.
        float gx=layout.landscape?w*.946f:w*.88f,gy=layout.landscape?h*.85f:h*.855f;
        float gw=s*.057f,gh=s*.037f;
        boolean clear=inside(gx,gy,gw,gh,w,h)&&!(gx+gw>=viewport.left&&gx-gw<=viewport.right&&gy+gh>=viewport.top&&gy-gh<=viewport.bottom);
        for(int i=0;i<ControlLayout.COUNT&&clear;i++){
            if(!layout.visible[i])continue;
            float dx=Math.abs(gx-layout.centerX(i,w,h)),dy=Math.abs(gy-layout.centerY(i,w,h));
            if(dx<gw+layout.halfW(i,w,h)&&dy<gh+layout.halfH(i,w,h))clear=false;
        }
        if(clear){
            c.save();c.translate(gx,gy);c.rotate(-24);
            for(int i=-2;i<=2;i++){
                float yy=i*s*.014f,half=s*(.043f-Math.abs(i)*.005f);
                fill(mix(body,Color.BLACK,.64f));rect(c,-half,yy-s*.0045f,half,yy+s*.0045f,s*.0045f);
                fill(mix(body,Color.WHITE,.26f));rect(c,-half,yy+s*.0045f,half,yy+s*.006f,s*.001f);
            }
            c.restore();
        }
    }
    private static boolean inside(float x,float y,float hx,float hy,float w,float h){return x-hx>0&&y-hy>0&&x+hx<w&&y+hy<h;}
    // Render the cross using only rectangles and axis-aligned lines. This
    // avoids Android's complex path tessellation entirely for the D-pad.
    private void fillCross(Canvas c,float x,float y,float lim,float arm){
        c.drawRect(x-lim,y-arm,x+lim,y+arm,p);
        c.drawRect(x-arm,y-lim,x+arm,y-arm,p);
        c.drawRect(x-arm,y+arm,x+arm,y+lim,p);
    }
    private void strokeCross(Canvas c,float x,float y,float lim,float arm){
        float[] xs={-arm,arm,arm,lim,lim,arm,arm,-arm,-arm,-lim,-lim,-arm},
                ys={-lim,-lim,-arm,-arm,arm,arm,lim,lim,arm,arm,-arm,-arm};
        p.setStrokeCap(Paint.Cap.SQUARE);
        for(int i=0;i<12;i++){int j=(i+1)%12;c.drawLine(x+xs[i],y+ys[i],x+xs[j],y+ys[j],p);}
        p.setStrokeCap(Paint.Cap.BUTT);
    }
    void key(Canvas c,int i,float x,float y,float hx,float hy,int top,int bottom,int outline,int text,int accent,int shellText,float opacity,int mask){
        boolean pressed=i==ControlLayout.DPAD?(mask&240)!=0:(mask&ControlLayout.BIT[i])!=0;
        float depression=pressed?hy*.025f:0;
        if(i==ControlLayout.DPAD){
            // Orthogonal cross-shaped recess. Avoid GPU CornerPathEffect tessellation
            // artifacts observed on the slow Android preview emulator.
            fill(alpha(mix(outline,Color.BLACK,.30f),opacity));fillCross(c,x,y,hx*.98f,hx*.365f);
            gradient(x,y-hy,x,y+hy,alpha(mix(top,Color.BLACK,.40f),opacity),alpha(mix(bottom,Color.BLACK,.23f),opacity));
            fillCross(c,x,y+depression,hx*.91f,hx*.300f);
            stroke(alpha(outline,opacity),Math.max(1,hx*.024f));strokeCross(c,x,y+depression,hx*.91f,hx*.300f);
            stroke(alpha(mix(top,Color.WHITE,.07f),opacity*.44f),Math.max(1,hx*.013f));strokeCross(c,x,y+depression,hx*.875f,hx*.275f);
            fill(alpha(mix(bottom,Color.BLACK,.37f),opacity));c.drawCircle(x,y+depression,hx*.127f,p);
            stroke(alpha(mix(top,Color.WHITE,.10f),opacity*.45f),Math.max(1,hx*.015f));c.drawCircle(x,y+depression,hx*.111f,p);
            direction(c,x,y+depression,hx,0,(mask&ControlLayout.UP)!=0,accent,bottom,opacity);
            direction(c,x,y+depression,hx,90,(mask&ControlLayout.RIGHT)!=0,accent,bottom,opacity);
            direction(c,x,y+depression,hx,180,(mask&ControlLayout.DOWN)!=0,accent,bottom,opacity);
            direction(c,x,y+depression,hx,270,(mask&ControlLayout.LEFT)!=0,accent,bottom,opacity);
        }else if(i==ControlLayout.A||i==ControlLayout.B){
            float rr=hx*.96f;
            fill(alpha(mix(outline,Color.BLACK,.25f),opacity));c.drawCircle(x,y,rr,p);
            fill(alpha(mix(top,Color.BLACK,.30f),opacity));c.drawCircle(x,y,rr*.90f,p);
            fill(Color.WHITE);
            p.setShader(new RadialGradient(x-rr*.24f,y-rr*.32f+depression,rr*1.36f,
                new int[]{alpha(mix(top,Color.WHITE,.25f),opacity),alpha(top,opacity),alpha(bottom,opacity)},new float[]{0,.42f,1},Shader.TileMode.CLAMP));
            c.drawCircle(x,y+depression,rr*.83f,p);
            stroke(alpha(outline,opacity),Math.max(1,rr*.025f));c.drawCircle(x,y+depression,rr*.83f,p);
            label(c,ControlLayout.LABEL[i],x,y+depression,rr*.78f,alpha(pressed?accent:text,opacity));
        }else if(i==ControlLayout.L||i==ControlLayout.R){
            float yy=hy*.74f,xx=hx*.98f;
            fill(alpha(outline,opacity));rect(c,x-xx,y-yy,x+xx,y+yy,yy*.43f);
            gradient(x,y-yy,x,y+yy,alpha(mix(top,Color.WHITE,.10f),opacity),alpha(bottom,opacity));
            rect(c,x-xx*.96f,y-yy*.86f+depression,x+xx*.96f,y+yy*.86f+depression,yy*.35f);
            stroke(alpha(mix(top,Color.WHITE,.24f),opacity*.56f),Math.max(1,hy*.035f));
            p.setStrokeCap(Paint.Cap.ROUND);c.drawLine(x-xx*.70f,y-yy*.57f+depression,x+xx*.70f,y-yy*.57f+depression,p);
            label(c,ControlLayout.LABEL[i],x,y+depression,yy*1.04f,alpha(pressed?accent:text,opacity));
        }else if(i==ControlLayout.START||i==ControlLayout.SELECT){
            // Original small oval controls, with the name engraved above the key.
            float xx=hx*.82f,yy=hy*.45f,cy=y+hy*.36f;
            label(c,ControlLayout.LABEL[i],x,y-hy*.50f,hy*.50f,alpha(shellText,opacity));
            fill(alpha(outline,opacity));rect(c,x-xx,cy-yy,x+xx,cy+yy,yy);
            gradient(x,cy-yy,x,cy+yy,alpha(top,opacity),alpha(bottom,opacity));
            rect(c,x-xx*.94f,cy-yy*.80f+depression,x+xx*.94f,cy+yy*.80f+depression,yy*.80f);
        }else{
            // Emulator shortcuts are deliberately distinct from game buttons.
            float xx=hx*.94f,yy=hy*.84f;
            fill(alpha(mix(outline,Color.BLACK,.08f),opacity*.88f));rect(c,x-xx,y-yy,x+xx,y+yy,yy*.34f);
            gradient(x,y-yy,x,y+yy,alpha(mix(top,Color.BLACK,.12f),opacity),alpha(bottom,opacity));
            rect(c,x-xx*.94f,y-yy*.84f,x+xx*.94f,y+yy*.84f,yy*.26f);
            String name=ControlLayout.LABEL[i];
            label(c,name,x,y,Math.min(yy*.94f,xx*1.70f/name.length()),alpha(text,opacity));
        }
    }
    private void direction(Canvas c,float x,float y,float radius,int rotation,boolean pressed,int accent,int bottom,float opacity){
        c.save();c.translate(x,y);c.rotate(rotation);
        float cy=-radius*.61f,rr=radius*.135f;
        mark.reset();mark.moveTo(0,cy-rr*.55f);mark.lineTo(-rr,cy+rr*.63f);mark.lineTo(rr,cy+rr*.63f);mark.close();
        fill(alpha(pressed?accent:mix(bottom,Color.BLACK,.45f),opacity));c.drawPath(mark,p);
        stroke(alpha(pressed?accent:mix(bottom,Color.WHITE,.30f),opacity*.70f),Math.max(1,radius*.010f));c.drawPath(mark,p);c.restore();
    }
    private void label(Canvas c,String text,float x,float y,float size,int color){
        fill(color);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextSize(Math.max(1,size));p.setTextAlign(Paint.Align.CENTER);
        c.drawText(text,x,y-(p.ascent()+p.descent())/2,p);
    }
}
