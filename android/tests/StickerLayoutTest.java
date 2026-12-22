package io.github.gbarecomp.mobile;

public final class StickerLayoutTest {
    private static int checks;
    private static void check(boolean v,String label){checks++;if(!v)throw new AssertionError(label);}
    private static String id(int n){return String.format(java.util.Locale.ROOT,"sticker-%032x.png",n);}
    private static void layout(float w,float h){
        ControlLayout controls=new ControlLayout(w>=h);controls.classicDefaults();
        DisplayLayout display=new DisplayLayout(w>=h);
        StickerLayout stickers=new StickerLayout();
        float l=display.centerX(w,h)-display.width(w,h)/2,r=l+display.width(w,h),t=display.centerY(w,h)-display.height(w,h)/2,b=t+display.height(w,h);
        for(int n=0;n<StickerLayout.MAX;n++){
            StickerLayout.Item item=stickers.add(id(n),n%2==0?1.5f:.6f,w,h,display,controls);
            check(item!=null,"sticker accepted");
            check(item.cx(w,h)-item.halfW(w,h)>=-.01f&&item.cx(w,h)+item.halfW(w,h)<=w+.01f,"x bounds");
            check(item.cy(w,h)-item.halfH(w,h)>=-.01f&&item.cy(w,h)+item.halfH(w,h)<=h+.01f,"y bounds");
            if(item.visible){
                check(!StickerLayout.overlap(item.cx(w,h),item.cy(w,h),item.halfW(w,h),item.halfH(w,h),l,t,r,b),"default avoids LCD");
                for(int i=0;i<ControlLayout.COUNT;i++){
                    float cx=controls.centerX(i,w,h),cy=controls.centerY(i,w,h),hw=controls.halfW(i,w,h),hh=controls.halfH(i,w,h);
                    check(!StickerLayout.overlap(item.cx(w,h),item.cy(w,h),item.halfW(w,h),item.halfH(w,h),cx-hw,cy-hh,cx+hw,cy+hh),"default avoids control");
                }
            }
        }
        check(stickers.add(id(10),1f,w,h,display,controls)==null,"cap");
        String saved=stickers.encode();StickerLayout copy=new StickerLayout();
        check(copy.decode(saved)&&copy.encode().equals(saved),"profile roundtrip");
        check(!copy.decode("../bad.png,0,0,.10,1,0,1")&&copy.encode().equals(saved),"path traversal rejected atomically");
        check(!copy.decode(id(20)+",NaN,0,.1,1,0,1"),"bad coordinate");
        check(!copy.decode(id(20)+",0,0,.1,1,45,1"),"bad rotation");
        check(!copy.decode(saved+";"+saved),"oversized profile");
        StickerLayout.Item item=copy.items.get(0);
        item.resize(1,w,h);check(item.size==StickerLayout.MAX_SIZE,"max size");
        item.turn(w,h);check(item.rotation==90,"rotation");
        item.move(-999,-999,w,h);check(item.cx(w,h)-item.halfW(w,h)>=-.01f&&item.cy(w,h)-item.halfH(w,h)>=-.01f,"drag bounds");
        item.visible=false;check(copy.find(item.cx(w,h),item.cy(w,h),w,h,false)!=0,"hidden sticker excluded");
        copy.items.clear();check(copy.decode("")&&copy.items.isEmpty(),"empty profile");
    }
    public static void main(String[] args){
        layout(2048,945);layout(1280,720);layout(945,2048);layout(720,740);layout(1080,720);
        check(!StickerLayout.validId("sticker-../abc.png"),"unsafe id");
        check(!StickerLayout.validAspect(Float.NaN),"bad aspect");
        System.out.println("PASS StickerLayout "+checks+" checks");
    }
}
