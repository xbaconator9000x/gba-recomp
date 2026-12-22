package io.github.gbarecomp.mobile;
import java.io.*;

/** Bounded input before invoking the Android image decoder. */
final class StickerPng {
    static final int MAX_INPUT=4*1024*1024,MAX_DIMENSION=4096,MAX_PIXELS=8*1024*1024;
    private static final byte[] PNG={(byte)137,80,78,71,13,10,26,10};
    static final class Input {
        final byte[] data;final int width,height;
        Input(byte[] d,int w,int h){data=d;width=w;height=h;}
    }
    static Input read(InputStream source)throws IOException{
        if(source==null)throw new IOException("Cannot open PNG");
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n,total=0;
        while((n=source.read(buffer))!=-1){
            if(n==0){int b=source.read();if(b<0)break;if(++total>MAX_INPUT)throw new IOException("PNG must be at most 4 MiB");out.write(b);continue;}
            total+=n;if(total>MAX_INPUT)throw new IOException("PNG must be at most 4 MiB");out.write(buffer,0,n);
        }
        byte[] data=out.toByteArray();
        if(data.length<33)throw new IOException("Invalid PNG header");
        for(int i=0;i<PNG.length;i++)if(data[i]!=PNG[i])throw new IOException("PNG image required");
        if(be32(data,8)!=13||data[12]!='I'||data[13]!='H'||data[14]!='D'||data[15]!='R')throw new IOException("Missing PNG IHDR");
        int w=be32(data,16),h=be32(data,20);
        if(w<1||h<1||w>MAX_DIMENSION||h>MAX_DIMENSION||(long)w*h>MAX_PIXELS)throw new IOException("Image too large or invalid (max 4096 px and 8 MP)");
        return new Input(data,w,h);
    }
    private static int be32(byte[] d,int at){return ((d[at]&255)<<24)|((d[at+1]&255)<<16)|((d[at+2]&255)<<8)|(d[at+3]&255);}
}
