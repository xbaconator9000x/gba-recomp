package io.github.gbarecomp.mobile;

public final class ControlLayoutTest {
    private static int checks;
    private static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    private static void defaults(boolean land,float w,float h){
        ControlLayout m=new ControlLayout(land);
        for(int i=0;i<ControlLayout.COUNT;i++){
            float cx=m.centerX(i,w,h),cy=m.centerY(i,w,h),rx=m.halfW(i,w,h),ry=m.halfH(i,w,h);
            check(cx-rx>=-.01f&&cx+rx<=w+.01f&&cy-ry>=-.01f&&cy+ry<=h+.01f,"inside "+i);
            check(land?(cx+rx<=.21f*w+.01f||cx-rx>=.79f*w-.01f):cy-ry>=.475f*h-.01f,"game clear "+i+" "+w+"x"+h);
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
        String encoded=m.encode();
        ControlLayout n=new ControlLayout(land);
        check(n.decode(encoded)&&n.encode().equals(encoded),"persistence roundtrip");
        check(!n.decode("NaN,0,.2;0,0,.2;0,0,.2;0,0,.2;0,0,.2;0,0,.2;0,0,.2")&&n.encode().equals(encoded),"invalid payload rejected atomically");
        check(!n.decode("1,2,3"),"truncation rejected");
        n.reset();
        check(n.size[ControlLayout.A]<ControlLayout.MAX_SIZE,"reset original size");
    }

    public static void main(String[] args){
        defaults(true,2048,820);
        defaults(true,1280,640);
        defaults(true,960,720);
        defaults(true,800,760);
        defaults(false,945,1900);
        defaults(false,720,1080);
        defaults(false,720,740);
        System.out.println("PASS ControlLayout "+checks+" checks, landscape/portrait, controls, diagonal, persistence and bounds");
    }
}
