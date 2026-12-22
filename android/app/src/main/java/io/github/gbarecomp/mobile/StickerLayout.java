package io.github.gbarecomp.mobile;

import java.util.ArrayList;
import java.util.HashSet;

/** Per-orientation/per-skin personal sticker metadata; no image data in preferences. */
final class StickerLayout {
    static final int IMPORT=110, MAX=8;
    static final float MIN=.04f, MAX_SIZE=.40f;
    final ArrayList<Item> items=new ArrayList<>();
    static final class Item {
        final String id;
        float x,y,size,aspect;
        int rotation;
        boolean visible;
        Item(String id,float x,float y,float size,float aspect,int rotation,boolean visible){
            this.id=id;this.x=x;this.y=y;this.size=size;this.aspect=aspect;this.rotation=rotation;this.visible=visible;
        }
        float width(float w,float h){return size*Math.min(w,h)*Math.min(1f,aspect);}
        float height(float w,float h){return size*Math.min(w,h)*Math.min(1f,1f/aspect);}
        float halfW(float w,float h){return (rotation%180==0?width(w,h):height(w,h))/2;}
        float halfH(float w,float h){return (rotation%180==0?height(w,h):width(w,h))/2;}
        float cx(float w,float h){float a=halfW(w,h);return ControlLayout.clamp(x*w,a,Math.max(a,w-a));}
        float cy(float w,float h){float a=halfH(w,h);return ControlLayout.clamp(y*h,a,Math.max(a,h-a));}
        void fit(float w,float h){if(w>0&&h>0){x=cx(w,h)/w;y=cy(w,h)/h;}}
        void move(float px,float py,float w,float h){if(w>0&&h>0){x=px/w;y=py/h;fit(w,h);}}
        void resize(float n,float w,float h){size=ControlLayout.clamp(n,MIN,MAX_SIZE);fit(w,h);}
        void turn(float w,float h){rotation=(rotation+90)%360;fit(w,h);}
        boolean contains(float px,float py,float w,float h){return Math.abs(px-cx(w,h))<=halfW(w,h)&&Math.abs(py-cy(w,h))<=halfH(w,h);}
    }
    static boolean validId(String id){return id!=null&&id.matches("sticker-[a-f0-9]{32}\\.png");}
    static boolean validAspect(float a){return Float.isFinite(a)&&a>=1f/4096&&a<=4096f;}
    int find(float x,float y,float w,float h,boolean includeHidden){
        for(int i=items.size()-1;i>=0;i--){Item s=items.get(i);if((includeHidden||s.visible)&&s.contains(x,y,w,h))return i;}
        return -1;
    }
    Item add(String id,float aspect,float w,float h,DisplayLayout display,ControlLayout controls){
        if(items.size()>=MAX||!validId(id)||!validAspect(aspect)||w<=0||h<=0)return null;
        for(Item s:items)if(s.id.equals(id))return null;
        Item next=new Item(id,.92f,.84f,.14f,aspect,0,true);
        float dl=display.centerX(w,h)-display.width(w,h)/2,dr=dl+display.width(w,h),dt=display.centerY(w,h)-display.height(w,h)/2,db=dt+display.height(w,h);
        boolean found=false;
        // Prefer a useful empty shell area and keep new art off the game's LCD.
        for(float sz:new float[]{.14f,.12f,.10f,.08f,.06f,.04f}){
            next.size=sz;
            for(int row=18;row>=1&&!found;row--)for(int col=19;col>=1&&!found;col--){
                float cx=col*w/20f,cy=row*h/20f,hw=next.halfW(w,h),hh=next.halfH(w,h);
                if(cx-hw<0||cx+hw>w||cy-hh<0||cy+hh>h||overlap(cx,cy,hw,hh,dl,dt,dr,db))continue;
                boolean clear=true;
                for(int i=0;i<ControlLayout.COUNT&&clear;i++)if(controls.visible[i]){
                    float x=controls.centerX(i,w,h),y=controls.centerY(i,w,h),rx=controls.halfW(i,w,h),ry=controls.halfH(i,w,h);
                    if(overlap(cx,cy,hw,hh,x-rx,y-ry,x+rx,y+ry))clear=false;
                }
                for(Item s:items)if(clear&&s.visible&&overlap(cx,cy,hw,hh,s.cx(w,h)-s.halfW(w,h),s.cy(w,h)-s.halfH(w,h),s.cx(w,h)+s.halfW(w,h),s.cy(w,h)+s.halfH(w,h)))clear=false;
                if(clear){next.x=cx/w;next.y=cy/h;found=true;}
            }
            if(found)break;
        }
        if(!found){next.size=.10f;next.visible=false;next.fit(w,h);}
        items.add(next);return next;
    }
    static boolean overlap(float cx,float cy,float hx,float hy,float l,float t,float r,float b){
        return cx+hx>l&&cx-hx<r&&cy+hy>t&&cy-hy<b;
    }
    String encode(){
        StringBuilder out=new StringBuilder();
        for(Item s:items){if(out.length()>0)out.append(';');out.append(s.id).append(',').append(s.x).append(',').append(s.y).append(',').append(s.size).append(',').append(s.aspect).append(',').append(s.rotation).append(',').append(s.visible?1:0);}
        return out.toString();
    }
    boolean decode(String value){
        if(value==null||value.isEmpty()){items.clear();return true;}
        String[] rows=value.split(";",-1);if(rows.length>MAX)return false;
        ArrayList<Item> result=new ArrayList<>();HashSet<String> ids=new HashSet<>();
        try{
            for(String row:rows){
                String[] a=row.split(",",-1);
                if(a.length!=7||!validId(a[0])||!ids.add(a[0])||(!a[6].equals("0")&&!a[6].equals("1")))return false;
                float x=Float.parseFloat(a[1]),y=Float.parseFloat(a[2]),size=Float.parseFloat(a[3]),aspect=Float.parseFloat(a[4]);int angle=Integer.parseInt(a[5]);
                if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(size)||!validAspect(aspect)||angle<0||angle>270||angle%90!=0)return false;
                result.add(new Item(a[0],ControlLayout.clamp(x,0,1),ControlLayout.clamp(y,0,1),ControlLayout.clamp(size,MIN,MAX_SIZE),aspect,angle,a[6].equals("1")));
            }
        }catch(NumberFormatException e){return false;}
        items.clear();items.addAll(result);return true;
    }
}
