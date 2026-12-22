package io.github.gbarecomp.mobile;

/** Normalised, independently persisted control geometry, shared by editor and touch hit testing. */
final class ControlLayout {
    static final int DPAD = 0, L = 1, R = 2, B = 3, A = 4, SELECT = 5, START = 6;
    static final int MENU=7, SAVE=8, LOAD=9, SPEED=10, REWIND=11, COUNT=12;
    static final int GAME_COUNT=7;
    static final String[] LABEL = {"D-pad", "L", "R", "B", "A", "SELECT", "START", "MENU", "SAVE", "LOAD", "SPEED", "REWIND"};
    static final int[] BIT = {0, 1 << 9, 1 << 8, 1 << 1, 1, 1 << 2, 1 << 3, 0,0,0,0,0};
    static final float MIN_SIZE = .055f, MAX_SIZE = .49f;
    static final int RIGHT = 1 << 4, LEFT = 1 << 5, UP = 1 << 6, DOWN = 1 << 7;

    final float[] x = new float[COUNT], y = new float[COUNT], size = new float[COUNT];
    final boolean[] visible=new boolean[COUNT];
    final boolean landscape;

    ControlLayout(boolean landscape) {
        this.landscape = landscape;
        reset();
    }

    void reset() {
        java.util.Arrays.fill(visible,true);
        // Generous short-edge dimensions. On tall/wide screens, controls use side rails;
        // narrow screens may deliberately overlay the image rather than reduce its size.
        if (landscape) {
            set(DPAD,.08f,.66f,.30f); set(L,.08f,.088f,.29f);set(R,.92f,.088f,.29f);
            set(B,.895f,.72f,.159f);set(A,.945f,.53f,.165f);
            set(SELECT,.055f,.27f,.18f);set(START,.945f,.27f,.18f);
            set(MENU,.044f,.94f,.14f);set(SAVE,.116f,.94f,.12f);set(LOAD,.92f,.94f,.16f);
            set(SPEED,.925f,.38f,.26f);set(REWIND,.075f,.385f,.26f);
        }else{
            set(DPAD,.23f,.70f,.38f);set(L,.165f,.49f,.28f);set(R,.835f,.49f,.28f);
            set(B,.70f,.76f,.20f);set(A,.86f,.65f,.20f);
            set(SELECT,.35f,.89f,.20f);set(START,.65f,.89f,.20f);
            set(MENU,.08f,.965f,.13f);set(SAVE,.26f,.965f,.14f);set(LOAD,.44f,.965f,.14f);
            set(SPEED,.65f,.965f,.18f);set(REWIND,.86f,.965f,.18f);
        }
    }

    /** Classic horizontal handheld arrangement, with GBA-like button groups.
     *  Keep emulator shortcuts separate and preserve the full native display. */
    void classicDefaults(){
        reset();
        if(landscape){
            set(DPAD,.075f,.44f,.30f);
            set(L,.08f,.080f,.29f);set(R,.92f,.080f,.29f);
            set(A,.945f,.43f,.165f);set(B,.895f,.58f,.159f);
            set(SELECT,.06f,.69f,.18f);set(START,.10f,.79f,.18f);
            set(REWIND,.075f,.207f,.26f);set(SPEED,.925f,.207f,.26f);
        }
    }

    void set(int index, float nx, float ny, float ns) {
        x[index] = clamp(nx, 0, 1);
        y[index] = clamp(ny, 0, 1);
        size[index] = clamp(ns, MIN_SIZE, MAX_SIZE);
    }

    // Keep edited controls within the viewport in both orientations. Defaults may
    // shrink horizontally on very narrow landscape devices, avoiding the screen.
    void fit(int index, float width, float height) {
        if (width <= 0 || height <= 0) return;
        float hx = halfW(index, width, height) / width;
        float hy = halfH(index, width, height) / height;
        x[index] = clamp(x[index], hx, Math.max(hx, 1-hx));
        y[index] = clamp(y[index], hy, Math.max(hy, 1-hy));
    }

    void move(int index, float px, float py, float width, float height) {
        if (width <= 0 || height <= 0) return;
        x[index] = clamp(px/width, 0, 1);
        y[index] = clamp(py/height, 0, 1);
        fit(index, width, height);
    }

    void resize(int index, float ns, float width, float height) {
        size[index] = clamp(ns, MIN_SIZE, MAX_SIZE);
        fit(index, width, height);
    }

    private float compactSize(int index, float width, float height) {
        // On landscape panels narrower than 16:10, scale the original default
        // controls proportionally. The edit size remains a user-controlled value.
        return size[index]*Math.min(width, height) * (landscape ? Math.min(1f,width/(height*1.15f)) : 1f);
    }

    float halfW(int i, float w, float h) { return compactSize(i,w,h)/2; }
    float halfH(int i, float w, float h) {
        return halfW(i,w,h) * (i == L || i == R || i == START || i == SELECT ? .46f : i==SPEED||i==REWIND ? .34f : i>=MENU ? .56f : 1f);
    }

    float centerX(int i,float w,float h) {
        float a=halfW(i,w,h);
        return clamp(x[i]*w,a,Math.max(a,w-a));
    }
    float centerY(int i,float w,float h) {
        float a=halfH(i,w,h);
        return clamp(y[i]*h,a,Math.max(a,h-a));
    }

    int find(float px,float py,float w,float h) {return find(px,py,w,h,false);}
    int find(float px,float py,float w,float h,boolean includeHidden) {
        // Pick the visually nearest centre if two controls intentionally overlap.
        int best=-1;
        float d=Float.POSITIVE_INFINITY;
        for (int i=0;i<COUNT;i++) {
            if(!visible[i]&&!includeHidden)continue;
            float hx=halfW(i,w,h),hy=halfH(i,w,h);
            if (hx<=0||hy<=0) continue;
            float dx=(px-centerX(i,w,h))/hx,dy=(py-centerY(i,w,h))/hy;
            if (Math.abs(dx)>1||Math.abs(dy)>1) continue;
            if ((i==A||i==B)&&dx*dx+dy*dy>1) continue;
            if (i==DPAD && dx*dx+dy*dy>1.35f) continue;
            float score=dx*dx+dy*dy;
            if (score<d){best=i;d=score;}
        }
        return best;
    }

    int inputAt(float px,float py,float w,float h) {
        int index=find(px,py,w,h);
        if (index<0) return 0;
        if (index>=GAME_COUNT)return 0;
        if (index!=DPAD)return BIT[index];
        float dx=(px-centerX(index,w,h))/halfW(index,w,h);
        float dy=(py-centerY(index,w,h))/halfH(index,w,h);
        // Eight-way pad: centre dead zone, then angular sectors. Thresholds
        // preserve deliberate diagonals while avoiding accidental opposite bits.
        if (dx*dx+dy*dy < .18f*.18f) return 0;
        float a=Math.abs(dx),b=Math.abs(dy);
        int bits=0;
        if(a>=b*.414214f)bits|=dx>0?RIGHT:LEFT;
        if(b>=a*.414214f)bits|=dy>0?DOWN:UP;
        return bits;
    }

    static int withoutOpposites(int bits) {
        if ((bits&(LEFT|RIGHT))==(LEFT|RIGHT))bits&=~(LEFT|RIGHT);
        if ((bits&(UP|DOWN))==(UP|DOWN))bits&=~(UP|DOWN);
        return bits&1023;
    }

    String encode() {
        StringBuilder s=new StringBuilder();
        for(int i=0;i<COUNT;i++) {
            if(i>0)s.append(';');
            s.append(x[i]).append(',').append(y[i]).append(',').append(size[i]).append(',').append(visible[i]?1:0);
        }
        return s.toString();
    }

    boolean decode(String text) {
        if(text==null)return false;
        String[] rows=text.split(";",-1);
        if(rows.length!=COUNT)return false;
        float[] xx=new float[COUNT], yy=new float[COUNT], zz=new float[COUNT];boolean[] vv=new boolean[COUNT];
        try {
            for(int i=0;i<COUNT;i++) {
                String[] cells=rows[i].split(",",-1);
                if(cells.length!=4||(!cells[3].equals("0")&&!cells[3].equals("1")))return false;vv[i]=cells[3].equals("1")||i==MENU;
                xx[i]=Float.parseFloat(cells[0]); yy[i]=Float.parseFloat(cells[1]); zz[i]=Float.parseFloat(cells[2]);
                if(!finite(xx[i])||!finite(yy[i])||!finite(zz[i]))return false;
            }
        }catch(NumberFormatException e){return false;}
        for(int i=0;i<COUNT;i++){set(i,xx[i],yy[i],zz[i]);visible[i]=vv[i];}
        return true;
    }

    private static boolean finite(float f){return !Float.isNaN(f)&&!Float.isInfinite(f);}
    static float clamp(float v,float min,float max){return finite(v)?Math.max(min,Math.min(max,v)):min;}
}
