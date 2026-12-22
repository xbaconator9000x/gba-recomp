package io.github.gbarecomp.mobile;

/** Game viewport geometry. The default is the largest complete 3:2 GBA image. */
final class DisplayLayout {
    final boolean landscape;
    float x, y, scale;
    boolean stretch;
    DisplayLayout(boolean landscape){this.landscape=landscape;reset();}
    void reset(){x=.5f;y=landscape?.5f:.20f;scale=1f;stretch=false;}
    float width(float w,float h){return (stretch?w:Math.min(w,h*1.5f))*scale;}
    float height(float w,float h){return (stretch?h:Math.min(h,w/1.5f))*scale;}
    float centerX(float w,float h){float half=width(w,h)/2;return ControlLayout.clamp(x*w,half,Math.max(half,w-half));}
    float centerY(float w,float h){float half=height(w,h)/2;return ControlLayout.clamp(y*h,half,Math.max(half,h-half));}
    void move(float px,float py,float w,float h){if(w<=0||h<=0)return;x=ControlLayout.clamp(px/w,0,1);y=ControlLayout.clamp(py/h,0,1);fit(w,h);}
    void resize(float s,float w,float h){scale=ControlLayout.clamp(s,.25f,1f);fit(w,h);}
    void fit(float w,float h){if(w>0&&h>0){x=centerX(w,h)/w;y=centerY(w,h)/h;}}
    String encode(){return x+","+y+","+scale+","+stretch;}
    boolean decode(String v){
        if(v==null)return false;String[] p=v.split(",",-1);if(p.length!=4||(!p[3].equals("true")&&!p[3].equals("false")))return false;
        try{float a=Float.parseFloat(p[0]),b=Float.parseFloat(p[1]),c=Float.parseFloat(p[2]);
            if(!Float.isFinite(a)||!Float.isFinite(b)||!Float.isFinite(c))return false;
            x=ControlLayout.clamp(a,0,1);y=ControlLayout.clamp(b,0,1);scale=ControlLayout.clamp(c,.25f,1f);stretch=Boolean.parseBoolean(p[3]);return true;
        }catch(NumberFormatException e){return false;}
    }
}
