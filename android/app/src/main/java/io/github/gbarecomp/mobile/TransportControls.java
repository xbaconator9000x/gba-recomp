package io.github.gbarecomp.mobile;

/** Pure routing/labels for the movable in-play speed and rewind controls. */
final class TransportControls {
    static final int SPEED_SLOWER=100, SPEED_TOGGLE=101, SPEED_FASTER=102, REWIND_HOLD_START=103, REWIND_HOLD_END=104;
    static final int HOLD_MS=330, REPEAT_MS=220, TAP_SAMPLES=6, HOLD_SAMPLES=2;
    static int speedAction(float px,float center,float halfWidth){
        float edge=halfWidth/3f;
        return px<center-edge?SPEED_SLOWER:px>center+edge?SPEED_FASTER:SPEED_TOGGLE;
    }
    static int nextSpeed(int current,int action){
        int index=current==0?4:Math.max(0,Math.min(3,current-1));
        if(action==SPEED_SLOWER)index=Math.max(0,index-1);
        else if(action==SPEED_FASTER)index=Math.min(4,index+1);
        else if(action==SPEED_TOGGLE)index=index==0?1:0;
        return index==4?0:index+1;
    }
    static String speedLabel(int speed){return speed==0?"∞":speed+"×";}
    static String historyTime(int samples){int n=Math.max(0,samples);return (n/2)+(n%2==0?"":".5")+"s";}
    static String historyLabel(int samples){
        int n=Math.max(0,samples);
        return historyTime(n)+" buffered";
    }
}
