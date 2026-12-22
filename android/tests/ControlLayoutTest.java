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

    private static void transport(){
        check(TransportControls.speedAction(10,100,90)==TransportControls.SPEED_SLOWER,"speed left");
        check(TransportControls.speedAction(100,100,90)==TransportControls.SPEED_TOGGLE,"speed centre");
        check(TransportControls.speedAction(190,100,90)==TransportControls.SPEED_FASTER,"speed right");
        int rate=1;for(int expected:new int[]{2,3,4,0,0}){
            rate=TransportControls.nextSpeed(rate,TransportControls.SPEED_FASTER);check(rate==expected,"speed increase");
        }
        for(int expected:new int[]{4,3,2,1,1}){
            rate=TransportControls.nextSpeed(rate,TransportControls.SPEED_SLOWER);check(rate==expected,"speed decrease");
        }
        check(TransportControls.nextSpeed(1,TransportControls.SPEED_TOGGLE)==2,"normal toggle speed");
        check(TransportControls.nextSpeed(0,TransportControls.SPEED_TOGGLE)==1,"unlimited toggle normal");
        check(TransportControls.historyLabel(15).equals("7.5s buffered"),"history half seconds");
        check(TransportControls.speedLabel(0).equals("∞"),"unlimited indicator");
        check(TransportControls.TAP_SAMPLES==6&&TransportControls.HOLD_SAMPLES==2,"bounded rewind steps");
        check(SkinColours.NAMES.length==23&&SkinColours.PALETTES.length==23,"complete colours");
        for(int[] palette:SkinColours.PALETTES){
            check(palette.length==6,"all colour channels");for(int col:palette)check((col>>>24)==255,"palette alpha opaque");
        }
        check(SkinColours.translucent(14)&&SkinColours.translucent(20)&&!SkinColours.translucent(21),"translucent flags");
        check(SkinColours.parseRgb("#FFDA20")==0xffffda20,"custom shell RGB");
        check(SkinColours.parseRgb("35AFCC")==0xff35afcc,"custom button RGB");
        check(SkinColours.parseRgb("ffffff")==0xffffffff,"custom white");
        check(SkinColours.parseRgb("bad")==-1,"invalid custom input");
        check(SkinColours.legibleText(0xffffffff)!=SkinColours.legibleText(0xff000000),"adaptive text contrast");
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
        transport();
        System.out.println("PASS ControlLayout "+checks+" checks, landscape/portrait, controls, diagonal, persistence and bounds");
    }
}
