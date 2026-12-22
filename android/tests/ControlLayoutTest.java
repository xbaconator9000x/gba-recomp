package io.github.gbarecomp.mobile;

public final class ControlLayoutTest {
    private static int checks;
    private static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    private static void defaults(boolean land,float w,float h){
        ControlLayout m=new ControlLayout(land);
        DisplayLayout d=new DisplayLayout(land);
        float vw=d.width(w,h),vh=d.height(w,h),vx=d.centerX(w,h)-vw/2,vy=d.centerY(w,h)-vh/2;
        check(Math.abs(vw/vh-1.5f)<.001f,"native aspect ratio");
        check(Math.abs(vw-Math.min(w,h*1.5f))<.01f,"largest complete display");
        check(vx>=-.01f&&vy>=-.01f&&vx+vw<=w+.01f&&vy+vh<=h+.01f,"display bounds");
        for(int i=0;i<ControlLayout.COUNT;i++){
            float cx=m.centerX(i,w,h),cy=m.centerY(i,w,h),rx=m.halfW(i,w,h),ry=m.halfH(i,w,h);
            check(cx-rx>=-.01f&&cx+rx<=w+.01f&&cy-ry>=-.01f&&cy+ry<=h+.01f,"inside "+i);
            if(w==2048&&h==945)check(cx+rx<=vx+.01f||cx-rx>=vx+vw-.01f,"wide phone game clear "+i);
            check(m.find(cx,cy,w,h)==i,"control centre "+i+" "+w+"x"+h);
            if(i!=ControlLayout.DPAD)check(m.inputAt(cx,cy,w,h)==ControlLayout.BIT[i],"button "+i);
        }
        float cx=m.centerX(ControlLayout.DPAD,w,h),cy=m.centerY(ControlLayout.DPAD,w,h);
        float r=m.halfW(ControlLayout.DPAD,w,h);
        check(m.inputAt(cx,cy,w,h)==0,"pad neutral");
        check(m.inputAt(cx+.7f*r,cy,w,h)==ControlLayout.RIGHT,"pad right");
        check(m.inputAt(cx-.7f*r,cy,w,h)==ControlLayout.LEFT,"pad left");
        check(m.inputAt(cx,cy-.7f*r,w,h)==ControlLayout.UP,"pad up");
        check(m.inputAt(cx,cy+.7f*r,w,h)==ControlLayout.DOWN,"pad down");
        check(m.inputAt(cx+.55f*r,cy-.55f*r,w,h)==(ControlLayout.RIGHT|ControlLayout.UP),"pad diagonal NE");
        check(m.inputAt(cx-.55f*r,cy+.55f*r,w,h)==(ControlLayout.LEFT|ControlLayout.DOWN),"pad diagonal SW");
        check(ControlLayout.withoutOpposites(ControlLayout.RIGHT|ControlLayout.LEFT|1)==1,"dual pointer opposite cleanup");
        check(ControlLayout.withoutOpposites(ControlLayout.UP|ControlLayout.RIGHT|3)==(ControlLayout.UP|ControlLayout.RIGHT|3),"multi button combo");
        // Drag/resize a control at both edges, ensuring the entire hitbox stays on screen.
        m.resize(ControlLayout.A,1f,w,h);m.move(ControlLayout.A,-500,-500,w,h);
        check(m.centerX(ControlLayout.A,w,h)-m.halfW(ControlLayout.A,w,h)>=-.01f,"edited left edge");
        m.move(ControlLayout.A,w+999,h+999,w,h);
        check(m.centerX(ControlLayout.A,w,h)+m.halfW(ControlLayout.A,w,h)<=w+.01f,"edited right edge");
        check(m.centerY(ControlLayout.A,w,h)+m.halfH(ControlLayout.A,w,h)<=h+.01f,"edited bottom edge");
        m.visible[ControlLayout.SAVE]=false;
        check(m.find(m.centerX(ControlLayout.SAVE,w,h),m.centerY(ControlLayout.SAVE,w,h),w,h)!=ControlLayout.SAVE,"hidden quick target disabled");
        check(m.find(m.centerX(ControlLayout.SAVE,w,h),m.centerY(ControlLayout.SAVE,w,h),w,h,true)==ControlLayout.SAVE,"hidden control selectable in editor");
        String encoded=m.encode();
        ControlLayout n=new ControlLayout(land);
        check(n.decode(encoded)&&n.encode().equals(encoded),"persistence roundtrip");
        check(!n.decode("NaN,0,.2;0,0,.2;0,0,.2;0,0,.2;0,0,.2;0,0,.2;0,0,.2")&&n.encode().equals(encoded),"invalid payload rejected atomically");
        check(!n.decode("1,2,3"),"truncation rejected");
        check(!n.visible[ControlLayout.SAVE],"visibility persisted");
        n.reset();
        check(n.visible[ControlLayout.SAVE],"visibility reset");
        check(n.size[ControlLayout.A]<ControlLayout.MAX_SIZE,"reset original size");
        d.resize(.65f,w,h);d.move(-100,-100,w,h);
        check(d.centerX(w,h)>=d.width(w,h)/2-.01f&&d.centerY(w,h)>=d.height(w,h)/2-.01f,"viewport edges fit");
        String data=d.encode();DisplayLayout copy=new DisplayLayout(land);
        check(copy.decode(data)&&copy.encode().equals(data),"viewport persistence");
        check(!copy.decode("NaN,0,.5,false")&&copy.encode().equals(data),"bad viewport rejected");
        d.resize(0f,w,h);check(d.scale==.25f,"minimum viewport size");
        d.reset();check(d.scale==1f,"display reset");

    }

    private static void classic(float w,float h){
        boolean land=w>=h;ControlLayout m=new ControlLayout(land);m.classicDefaults();
        DisplayLayout d=new DisplayLayout(land);
        float vx=d.centerX(w,h)-d.width(w,h)/2,vr=vx+d.width(w,h);
        for(int i=0;i<ControlLayout.COUNT;i++){
            float cx=m.centerX(i,w,h),cy=m.centerY(i,w,h),rx=m.halfW(i,w,h),ry=m.halfH(i,w,h);
            check(cx-rx>=-.01f&&cx+rx<=w+.01f&&cy-ry>=-.01f&&cy+ry<=h+.01f,"classic bounds "+i);
            check(m.find(cx,cy,w,h)==i,"classic centre "+i+" "+w+"x"+h);
            if(w==2048&&h==945)check(cx+rx<=vx+.01f||cx-rx>=vr-.01f,"classic game clear "+i);
        }
        check(m.centerX(ControlLayout.A,w,h)>m.centerX(ControlLayout.B,w,h)&&m.centerY(ControlLayout.A,w,h)<m.centerY(ControlLayout.B,w,h),"classic diagonal A/B");
        float x=m.centerX(ControlLayout.DPAD,w,h),y=m.centerY(ControlLayout.DPAD,w,h),r=m.halfW(ControlLayout.DPAD,w,h);
        check(m.inputAt(x+.55f*r,y-.55f*r,w,h)==(ControlLayout.RIGHT|ControlLayout.UP),"classic diagonal touch");
        check(m.inputAt(x-.7f*r,y,w,h)==ControlLayout.LEFT,"classic left");
        String encoded=m.encode();ControlLayout copy=new ControlLayout(land);
        check(copy.decode(encoded)&&copy.encode().equals(encoded),"classic layout persistence");
    }

    public static void main(String[] args){
        defaults(true,2048,945);
        defaults(true,2048,820);
        defaults(true,1280,640);
        defaults(true,960,720);
        defaults(true,800,760);
        defaults(false,945,1900);
        defaults(false,720,1080);
        defaults(false,720,740);
        classic(2048,945);classic(2048,820);classic(1280,720);classic(960,720);classic(800,760);classic(945,2048);classic(720,1080);classic(720,740);
        System.out.println("PASS ControlLayout "+checks+" checks, landscape/portrait, controls, diagonal, persistence and bounds");
    }
}
