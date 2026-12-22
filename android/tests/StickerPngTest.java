package io.github.gbarecomp.mobile;

import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;

public final class StickerPngTest {
    private static int checks;
    private static void check(boolean v,String label){checks++;if(!v)throw new AssertionError(label);}
    private static void rejects(byte[] value,String label)throws Exception{
        try{StickerPng.read(new ByteArrayInputStream(value));throw new AssertionError(label);}catch(IOException expected){checks++;}
    }
    public static void main(String[] args)throws Exception{
        BufferedImage in=new BufferedImage(32,48,BufferedImage.TYPE_INT_ARGB);
        in.setRGB(6,7,0x80ffaa00);ByteArrayOutputStream bytes=new ByteArrayOutputStream();ImageIO.write(in,"PNG",bytes);
        byte[] png=bytes.toByteArray();StickerPng.Input accepted=StickerPng.read(new ByteArrayInputStream(png));
        check(accepted.width==32&&accepted.height==48,"transparent PNG dimensions");
        BufferedImage decoded=ImageIO.read(new ByteArrayInputStream(accepted.data));
        check(decoded.getRGB(0,0)==0&&decoded.getRGB(6,7)==0x80ffaa00,"input bytes preserve transparency");
        rejects(new byte[33],"bad signature");rejects(new byte[1],"truncated");
        byte[] copy=png.clone();copy[12]='X';rejects(copy,"bad IHDR");
        copy=png.clone();ByteBuffer.wrap(copy).putInt(16,5000);rejects(copy,"max edge");
        copy=png.clone();ByteBuffer.wrap(copy).putInt(16,4096).putInt(20,4096);rejects(copy,"max pixels");
        copy=png.clone();ByteBuffer.wrap(copy).putInt(16,-1);rejects(copy,"negative size");
        rejects(new byte[StickerPng.MAX_INPUT+1],"input bytes cap");
        System.out.println("PASS StickerPng "+checks+" checks");
    }
}
