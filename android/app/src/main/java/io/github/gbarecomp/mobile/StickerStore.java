package io.github.gbarecomp.mobile;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.util.UUID;

/** All personal PNGs stay in app-private local storage. No networking or source embedding. */
final class StickerStore {
    static final int MAX_STORED=512, MAX_FILES=64;
    private final File dir;
    static final class Imported {
        final String id;final Bitmap bitmap;final float aspect;
        Imported(String id,Bitmap bitmap){this.id=id;this.bitmap=bitmap;aspect=(float)bitmap.getWidth()/bitmap.getHeight();}
    }
    StickerStore(Context context){dir=new File(context.getFilesDir(),"skin-stickers");}
    Imported store(InputStream source)throws IOException {
        if(source==null)throw new IOException("Cannot open PNG");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Sticker folder unavailable");
        File[] files=dir.listFiles((d,name)->StickerLayout.validId(name));
        if(files==null||files.length>=MAX_FILES)throw new IOException("Sticker storage is full; delete an old sticker first");
        StickerPng.Input input=StickerPng.read(source);byte[] data=input.data;
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(data,0,data.length,bounds);
        int w=bounds.outWidth,h=bounds.outHeight;
        if(w!=input.width||h!=input.height)throw new IOException("PNG decoding header mismatch");
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
        opts.inSampleSize=1;while(Math.max(w,h)/opts.inSampleSize>MAX_STORED)opts.inSampleSize*=2;
        Bitmap bitmap=BitmapFactory.decodeByteArray(data,0,data.length,opts);
        if(bitmap==null)throw new IOException("PNG decoding failed");
        if(Math.max(bitmap.getWidth(),bitmap.getHeight())>MAX_STORED){
            float scale=MAX_STORED/(float)Math.max(bitmap.getWidth(),bitmap.getHeight());
            Bitmap scaled=Bitmap.createScaledBitmap(bitmap,Math.max(1,Math.round(bitmap.getWidth()*scale)),Math.max(1,Math.round(bitmap.getHeight()*scale)),true);bitmap.recycle();bitmap=scaled;
        }
        String id="sticker-"+UUID.randomUUID().toString().replace("-","")+".png";File file=new File(dir,id),tmp=new File(dir,id+".tmp");
        try(FileOutputStream f=new FileOutputStream(tmp)){
            if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,f))throw new IOException("Cannot save sticker");f.getFD().sync();
        }catch(IOException e){tmp.delete();bitmap.recycle();throw e;}
        if(!tmp.renameTo(file)){tmp.delete();bitmap.recycle();throw new IOException("Cannot save sticker");}
        return new Imported(id,bitmap);
    }
    Bitmap load(String id){
        if(!StickerLayout.validId(id))return null;File file=new File(dir,id);
        if(!file.isFile()||file.length()>2L*1024*1024)return null;
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),bounds);
        if(bounds.outWidth<1||bounds.outHeight<1||bounds.outWidth>MAX_STORED||bounds.outHeight>MAX_STORED)return null;
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(file.getPath(),opts);
    }
    void delete(String id){if(StickerLayout.validId(id))new File(dir,id).delete();}
}
