package io.github.gbarecomp.mobile;

/** Original procedural colour collection. Existing palette indices are stable. */
final class SkinColours {
    static final String[] NAMES={
        "Charcoal","Mint handheld","Retro sand","Transparent violet",
        "Classic Indigo","Classic Graphite","Classic Jade",
        "Pearl White","Platinum Silver","Onyx Black","Cobalt Blue","Flame Red",
        "Spice Orange","Candy Pink","Clear Rose","Clear Smoke","Clear Green",
        "Lime Green","Ocean Teal","Clear Glacier","Atomic Violet",
        "Pikachu-inspired Yellow","Gengar-inspired Plum"
    };
    // Shell, top, bottom, outline, label, active accent.
    static final int[][] PALETTES={
        {0xff172031,0xff64738c,0xff34435a,0xffa9b7cc,0xfff5f7ff,0xff72ccff},
        {0xff294c44,0xff8cbda7,0xff497c67,0xffbddece,0xff102e26,0xffd5fba8},
        {0xffd6cab5,0xffc6b89e,0xff947e67,0xfff4e9d5,0xff392a25,0xffa74c61},
        {0xff201c33,0xff8779ad,0xff55486f,0xffc8bbe9,0xfff7efff,0xffeb99ff},
        {0xff514982,0xff77778c,0xff292b3d,0xff181926,0xfff1edf9,0xffb8b2f3},
        {0xff39444d,0xff777e84,0xff242a30,0xff141a1e,0xffeef3f4,0xffb3d6e3},
        {0xff386b64,0xff8da49a,0xff263f3c,0xff14312c,0xffe9f7ef,0xffc2e5bc},
        {0xffe8e5da,0xffefeee8,0xffaca9a4,0xff8a8987,0xff2a2e37,0xff718bb5},
        {0xffaeb7c0,0xffe0e3e8,0xff949ca8,0xff596371,0xff263341,0xff97e1f1},
        {0xff24292d,0xffd5d7d8,0xff90999c,0xff11171b,0xff20272c,0xffc9d9dd},
        {0xff244aa8,0xffd8dce8,0xff8998bc,0xff1e3265,0xff253254,0xffc5e7ff},
        {0xffb83a36,0xfff1bdab,0xff9b413d,0xff692825,0xff29242a,0xffffd6ad},
        {0xffe88726,0xfff4eddc,0xffc5ac93,0xffa95517,0xff343132,0xffffe6af},
        {0xffd38eb2,0xfff6dce9,0xffb77e9e,0xff935478,0xff402b40,0xfff6d6f0},
        {0xffb36c76,0xfff9dadd,0xffb48289,0xff754556,0xff493744,0xfff9bac4},
        {0xff797b8a,0xffd9d9e3,0xff9598aa,0xff4d4e60,0xff363540,0xffcbc7f3},
        {0xff428c49,0xffe1eccb,0xff9bb68c,0xff236437,0xff263e2b,0xffc9ff9c},
        {0xff91bb25,0xffe3ebc0,0xffb0b983,0xff617c23,0xff364521,0xffe5ffb3},
        {0xff218597,0xffd2e2e4,0xff86adb4,0xff155466,0xff183d4b,0xffbaf5ff},
        {0xffb8cbcf,0xffeaf7f5,0xffa1bfc2,0xff65818b,0xff32444c,0xffe7fffb},
        {0xff8472a6,0xffe4d8f3,0xffb4a0ce,0xff574268,0xff443451,0xffe7cdfd},
        {0xffe9bc2e,0xffdc5950,0xff8f2d30,0xff5e382a,0xfffff3d1,0xfff9ea84},
        {0xff624576,0xffad719c,0xff562f65,0xff301b41,0xffffe4ef,0xffee7993}
    };
    static boolean translucent(int index){return index==14||index==15||index==16||index==19||index==20;}
    static int parseRgb(String value){
        String s=value.trim();if(s.startsWith("#"))s=s.substring(1);
        if(!s.matches("[0-9a-fA-F]{6}"))return -1;
        return 0xff000000|Integer.parseInt(s,16);
    }
    static int legibleText(int rgb) {
        return brightness(rgb)>150?0xff202535:0xfff5f7ff;
    }
    static int onDark(int rgb){
        if(brightness(rgb)>135)return rgb|0xff000000;
        return blendWhite(rgb,.60f);
    }
    private static int brightness(int c){return (299*((c>>16)&255)+587*((c>>8)&255)+114*(c&255))/1000;}
    private static int blendWhite(int c,float f){
        int r=Math.round(((c>>16)&255)+(255-((c>>16)&255))*f),g=Math.round(((c>>8)&255)+(255-((c>>8)&255))*f),b=Math.round((c&255)+(255-(c&255))*f);
        return 0xff000000|(r<<16)|(g<<8)|b;
    }
}
