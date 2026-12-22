package io.github.gbarecomp.mobile.test;
import android.app.Instrumentation;
import android.os.Bundle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.lang.reflect.Method;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

public class NativeSmoke extends Instrumentation {
 static Method get(Class<?> c,String name,Class<?>... args)throws Exception{
  Method m=c.getDeclaredMethod(name,args);m.setAccessible(true);return m;
 }
 @Override public void onCreate(Bundle args) {super.onCreate(args);start();}
 @Override public void onStart(){
  Bundle out=new Bundle();
  try{
   Class<?> c=getTargetContext().getClassLoader().loadClass("io.github.gbarecomp.mobile.MainActivity");
   Method open=get(c,"nativeOpen",byte[].class,String.class,String.class),frame=get(c,"nativeFrame",int.class,int[].class,short[].class),exec=get(c,"nativeExecuted"),
      load=get(c,"nativeLoadSlot",int.class),save=get(c,"nativeSaveSlot",int.class),importSave=get(c,"nativeImportSave",byte[].class),exportSave=get(c,"nativeExportSave"),
      enable=get(c,"nativeRewindEnable",int.class),available=get(c,"nativeRewindAvailable"),rewind=get(c,"nativeRewind",int.class),flush=get(c,"nativeSave");
   byte[] rom=new byte[4096];ByteBuffer b=ByteBuffer.wrap(rom).order(ByteOrder.LITTLE_ENDIAN);
   b.putInt(0,0xea00002e);b.putInt(0xc0,0xe3a03405);b.putInt(0xc4,0xe3a0401f);b.putInt(0xc8,0xe1c340b0);b.putInt(0xcc,0xeafffffe);
   System.arraycopy("FLASH1M_V103\0".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,rom,0x300,13);
   File dir=new File(getTargetContext().getCacheDir(),"features-"+System.nanoTime());if(!dir.mkdir())throw new IllegalStateException("test folder");
   File path=new File(dir,"game.sav");
   String tcc=new File(getTargetContext().getApplicationInfo().nativeLibraryDir,"libtcc.so").toString();
   int blocks=(Integer)open.invoke(null,rom,path.toString(),tcc);
   if(blocks<=0)throw new IllegalStateException("No native blocks compiled");
   byte[] first=new byte[131072];Arrays.fill(first,(byte)0xff);first[12]=0x42;
   importSave.invoke(null,(Object)first);
   save.invoke(null,0);
   byte[] second=first.clone();second[12]=0x61;
   importSave.invoke(null,(Object)second);
   try{importSave.invoke(null,(Object)new byte[]{1,2,3});throw new IllegalStateException("Accepted wrong-size save");}catch(java.lang.reflect.InvocationTargetException expected){}
   if(!Arrays.equals((byte[])exportSave.invoke(null),second))throw new IllegalStateException("Export mismatch");
   load.invoke(null,0);flush.invoke(null);
   if(!Arrays.equals(Files.readAllBytes(path.toPath()),second))throw new IllegalStateException("State load overwrote cartridge save");
   if(!Arrays.equals((byte[])exportSave.invoke(null),first))throw new IllegalStateException("State did not restore backup memory");
   enable.invoke(null,1);
   int[] pix=new int[240*160];short[] pcm=new short[4096];
   for(int i=0;i<60;i++)frame.invoke(null,0,pix,pcm);
   if((int)available.invoke(null)<2)throw new IllegalStateException("Rewind didn't capture history");
   if((int)rewind.invoke(null,1)!=1)throw new IllegalStateException("Rewind failed");
   frame.invoke(null,0,pix,pcm);long calls=(Long)exec.invoke(null);
   if(calls<=0)throw new IllegalStateException("No native calls");
   for(int color:pix)if(color!=0xffff0000)throw new IllegalStateException("Bad pixel after rewind");
   flush.invoke(null);
   if(!Arrays.equals(Files.readAllBytes(path.toPath()),second))throw new IllegalStateException("Rewind overwrote cartridge save");
   out.putString("stream","PASS_ANDROID_FEATURES blocks="+blocks+" native_calls="+calls+" pixels="+pix.length+" flash_export=131072 wrong_size_rejected=true state_load_preserved_sav=true rewind_preserved_sav=true\n");
   finish(-1,out);
  }catch(Throwable e){Throwable z=e.getCause()==null?e:e.getCause();out.putString("stream","FAIL_ANDROID_FEATURES "+z.toString()+"\n");finish(0,out);}
 }
}
