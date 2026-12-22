package io.github.gbarecomp.mobile.test;
import android.app.Instrumentation;
import android.app.Activity;
import android.content.Intent;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.graphics.Bitmap;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import android.os.Bundle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.lang.reflect.Method;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

public class NativeSmoke extends Instrumentation {
 private boolean visualOnly;
 private String stickerStage;
 static Method get(Class<?> c,String name,Class<?>... args)throws Exception{
  Method m=c.getDeclaredMethod(name,args);m.setAccessible(true);return m;
 }
 @Override public void onCreate(Bundle args) {super.onCreate(args);visualOnly="true".equals(args.getString("visualOnly"));stickerStage=args.getString("stickerStage");start();}
 static Field field(Class<?> c,String name)throws Exception{Field f=c.getDeclaredField(name);f.setAccessible(true);return f;}
 static Object val(Object o,String name)throws Exception{return field(o.getClass(),name).get(o);}
 void assertUi(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
 void touch(View view,int action,float x,float y,long down){
  runOnMainSync(()->{MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);view.dispatchTouchEvent(e);e.recycle();});
 }
 float[] position(Object control,int id,int segment)throws Exception{
  Object model=val(control,"layout");View overlay=(View)val(control,"overlay");Class<?> k=model.getClass();
  float w=overlay.getWidth(),h=overlay.getHeight();
  float x=(Float)get(k,"centerX",int.class,float.class,float.class).invoke(model,id,w,h);
  float y=(Float)get(k,"centerY",int.class,float.class,float.class).invoke(model,id,w,h);
  float hx=(Float)get(k,"halfW",int.class,float.class,float.class).invoke(model,id,w,h);
  return new float[]{x+segment*hx*.70f,y};
 }
 void tap(View overlay,float[] xy){long down=SystemClock.uptimeMillis();touch(overlay,MotionEvent.ACTION_DOWN,xy[0],xy[1],down);touch(overlay,MotionEvent.ACTION_UP,xy[0],xy[1],down);}
 void await(Activity a,String flag,boolean value,int ms)throws Exception{
  long end=SystemClock.uptimeMillis()+ms;while(SystemClock.uptimeMillis()<end){
   if((boolean)val(a,flag)==value)return;Thread.sleep(40);
  }throw new IllegalStateException("UI state timeout "+flag+"="+value);
 }
 void transportUi(Class<?> c)throws Exception{
  Intent intent=new Intent(getTargetContext(),c);intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  Activity a=startActivitySync(intent);waitForIdleSync();
  runOnMainSync(()->{try{
   a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);field(c,"loaded").setBoolean(a,true);field(c,"speed").setInt(a,1);field(c,"rewindEnabled").setBoolean(a,true);
   ((View)val(a,"launcher")).setVisibility(View.GONE);get(c,"refreshTransport").invoke(a);get(c,"startLoop").invoke(a);
  }catch(Exception e){throw new RuntimeException(e);}});waitForIdleSync();
  Object controls=val(a,"controls");View overlay=(View)val(controls,"overlay");
  long layoutEnd=SystemClock.uptimeMillis()+10000;while(overlay.getWidth()<=overlay.getHeight()&&SystemClock.uptimeMillis()<layoutEnd)Thread.sleep(100);
  assertUi(overlay.getWidth()>overlay.getHeight(),"landscape layout did not settle");
  // Actual finger event route through the on-screen movable strip.
  tap(overlay,position(controls,10,1));assertUi((int)val(a,"speed")==2,"inline plus did not set 2x");
  tap(overlay,position(controls,10,0));assertUi((int)val(a,"speed")==1,"inline centre did not reset 1x");
  long limit=SystemClock.uptimeMillis()+18000;
  while((int)val(a,"rewindSamples")<5&&SystemClock.uptimeMillis()<limit)Thread.sleep(80);
  assertUi((int)val(a,"rewindSamples")>=5,"inline rewind history never populated");
  int initialHistory=(int)val(a,"rewindSamples");float[] point=position(controls,11,0);long down=SystemClock.uptimeMillis();
  touch(overlay,MotionEvent.ACTION_DOWN,point[0],point[1],down);
  await(a,"rewinding",true,5000);
  long stepEnd=SystemClock.uptimeMillis()+10000;while((int)val(a,"rewindSamples")>=initialHistory&&SystemClock.uptimeMillis()<stepEnd)Thread.sleep(50);
  assertUi((int)val(a,"rewindSamples")<initialHistory,"hold did not consume samples");
  touch(overlay,MotionEvent.ACTION_UP,point[0],point[1],down);
  await(a,"rewinding",false,5000);await(a,"busy",false,5000);await(a,"running",true,5000);

  // Verify full-display game viewport; synthetic test cartridge only.
  Bitmap screenshot=getUiAutomation().takeScreenshot();
  if(screenshot!=null){File out=new File(getTargetContext().getExternalCacheDir(),"inline-transport-smoke.png");try(FileOutputStream stream=new FileOutputStream(out)){screenshot.compress(Bitmap.CompressFormat.PNG,100,stream);}screenshot.recycle();}
  runOnMainSync(a::finish);waitForIdleSync();
 }
 void visualUi(Class<?> c)throws Exception{
  Intent intent=new Intent(getTargetContext(),c);intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  Activity a=startActivitySync(intent);waitForIdleSync();
  runOnMainSync(()->{try{
   a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
   ((View)val(a,"launcher")).setVisibility(View.GONE);
   Object controls=val(a,"controls");
   get(controls.getClass(),"applySkin",int.class).invoke(controls,4);
   get(controls.getClass(),"setTransportState",int.class,boolean.class,int.class,boolean.class).invoke(controls,2,true,15,false);
   int[] pixels=new int[240*160];Arrays.fill(pixels,0xffb72727);
   Object screen=val(a,"screen");get(screen.getClass(),"update",int[].class).invoke(screen,(Object)pixels);
  }catch(Exception e){throw new RuntimeException(e);}});
  waitForIdleSync();Object controls=val(a,"controls");View overlay=(View)val(controls,"overlay");
  long end=SystemClock.uptimeMillis()+12000;while(overlay.getWidth()<=overlay.getHeight()&&SystemClock.uptimeMillis()<end)Thread.sleep(100);
  assertUi(overlay.getWidth()>overlay.getHeight(),"visual landscape failed");
  // Wait for Android to draw a stable frame without running a CPU-heavy guest.
  Thread.sleep(1800);waitForIdleSync();
  Bitmap screenshot=getUiAutomation().takeScreenshot();
  assertUi(screenshot!=null,"visual screenshot unavailable");
  File out=new File(getTargetContext().getExternalCacheDir(),"inline-transport-final-visual.png");
  try(FileOutputStream stream=new FileOutputStream(out)){screenshot.compress(Bitmap.CompressFormat.PNG,100,stream);}
  screenshot.recycle();runOnMainSync(a::finish);waitForIdleSync();
 }
 void stickerUi(Class<?> c,String stage)throws Exception{
  Intent intent=new Intent(getTargetContext(),c);intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  Activity a=startActivitySync(intent);waitForIdleSync();
  runOnMainSync(()->{try{
   a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
   ((View)val(a,"launcher")).setVisibility(View.GONE);
   Object screen=val(a,"screen");int[] pixels=new int[240*160];Arrays.fill(pixels,0xff223e55);
   get(screen.getClass(),"update",int[].class).invoke(screen,(Object)pixels);
  }catch(Exception e){throw new RuntimeException(e);}});
  waitForIdleSync();Object controls=val(a,"controls");View overlay=(View)val(controls,"overlay");
  long end=SystemClock.uptimeMillis()+12000;while(overlay.getWidth()<=overlay.getHeight()&&SystemClock.uptimeMillis()<end)Thread.sleep(100);
  assertUi(overlay.getWidth()>overlay.getHeight(),"sticker landscape failed");
  // Both processes use a known dedicated synthetic test profile.
  runOnMainSync(()->{try{get(controls.getClass(),"applySkin",int.class).invoke(controls,4);}catch(Exception e){throw new RuntimeException(e);}});
  android.content.SharedPreferences marker=getTargetContext().getSharedPreferences("synthetic-sticker-smoke",0);
  Object store=get(controls.getClass(),"stickerStore").invoke(controls);
  Object model=val(controls,"stickers");
  if("create".equals(stage)){
   Bitmap art=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888);
   android.graphics.Canvas work=new android.graphics.Canvas(art);android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
   p.setColor(0xfff7cc53);android.graphics.Path star=new android.graphics.Path();
   for(int j=0;j<10;j++){double angle=-Math.PI/2+j*Math.PI/5;float r=j%2==0?21:9;float x=24+(float)Math.cos(angle)*r,y=24+(float)Math.sin(angle)*r;if(j==0)star.moveTo(x,y);else star.lineTo(x,y);}star.close();work.drawPath(star,p);
   java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();art.compress(Bitmap.CompressFormat.PNG,100,bytes);art.recycle();
   Object imported=get(store.getClass(),"store",java.io.InputStream.class).invoke(store,new java.io.ByteArrayInputStream(bytes.toByteArray()));
   String id=(String)val(imported,"id");Bitmap bitmap=(Bitmap)val(imported,"bitmap");
   assertUi((bitmap.getPixel(0,0)>>>24)==0&&(bitmap.getPixel(24,24)>>>24)==255,"import transparency lost");
   runOnMainSync(()->{try{get(controls.getClass(),"addImportedSticker",imported.getClass()).invoke(controls,imported);get(controls.getClass(),"finishEditing").invoke(controls);}catch(Exception e){throw new RuntimeException(e);}});
   @SuppressWarnings("unchecked") java.util.ArrayList<Object> items=(java.util.ArrayList<Object>)val(model,"items");
   Object item=items.get(items.size()-1);assertUi(id.equals(val(item,"id")),"import did not enter layout");
   // Draw the actual Android view to a bitmap (omits unrelated System UI ANR).
   final Bitmap capture=Bitmap.createBitmap(((View)controls).getWidth(),((View)controls).getHeight(),Bitmap.Config.ARGB_8888);
   runOnMainSync(()->((View)controls).draw(new android.graphics.Canvas(capture)));
   File picture=new File(getTargetContext().getExternalCacheDir(),"personal-sticker-view.png");
   try(FileOutputStream stream=new FileOutputStream(picture)){capture.compress(Bitmap.CompressFormat.PNG,100,stream);}capture.recycle();
   // Deliberately overlap A, then verify actual play touch hit-testing is unaffected.
   float[] xy=position(controls,4,0);
   runOnMainSync(()->{try{get(item.getClass(),"move",float.class,float.class,float.class,float.class).invoke(item,xy[0],xy[1],(float)overlay.getWidth(),(float)overlay.getHeight());get(controls.getClass(),"persistStickers").invoke(controls);}catch(Exception e){throw new RuntimeException(e);}});
   long down=SystemClock.uptimeMillis();touch(overlay,MotionEvent.ACTION_DOWN,xy[0],xy[1],down);
   assertUi(((java.util.concurrent.atomic.AtomicInteger)val(a,"touch")).get()==1,"sticker blocked A press");
   touch(overlay,MotionEvent.ACTION_UP,xy[0],xy[1],down);assertUi(((java.util.concurrent.atomic.AtomicInteger)val(a,"touch")).get()==0,"A did not release");
   marker.edit().putString("id",id).putFloat("x",(float)val(item,"x")).putFloat("y",(float)val(item,"y")).commit();
  }else if("reopen".equals(stage)){
   String id=marker.getString("id","");assertUi(!id.isEmpty(),"test marker absent");
   @SuppressWarnings("unchecked") java.util.ArrayList<Object> items=(java.util.ArrayList<Object>)val(model,"items");
   Object match=null;for(Object item:items)if(id.equals(val(item,"id")))match=item;
   assertUi(match!=null,"sticker metadata not cold-reopened");
   assertUi(Math.abs((float)val(match,"x")-marker.getFloat("x",-1))<.001f&&Math.abs((float)val(match,"y")-marker.getFloat("y",-1))<.001f,"sticker position not persisted");
   Bitmap recovered=(Bitmap)get(store.getClass(),"load",String.class).invoke(store,id);
   assertUi(recovered!=null&&(recovered.getPixel(0,0)>>>24)==0&&(recovered.getPixel(24,24)>>>24)==255,"PNG not cold-reopened");
   recovered.recycle();Object item=match;
   // Remove only the generated test fixture, never any other stored PNG.
   runOnMainSync(()->{try{items.remove(item);get(controls.getClass(),"persistStickers").invoke(controls);get(store.getClass(),"delete",String.class).invoke(store,id);}catch(Exception e){throw new RuntimeException(e);}});
  }else throw new IllegalStateException("Unexpected sticker test stage");
  runOnMainSync(a::finish);waitForIdleSync();
 }
 @Override public void onStart(){
  Bundle out=new Bundle();
  try{
   Class<?> c=getTargetContext().getClassLoader().loadClass("io.github.gbarecomp.mobile.MainActivity");
   if(stickerStage!=null){stickerUi(c,stickerStage);out.putString("stream","PASS_ANDROID_STICKER_"+stickerStage.toUpperCase(java.util.Locale.ROOT)+"\n");finish(-1,out);return;}
   if(visualOnly){visualUi(c);out.putString("stream","PASS_ANDROID_VISUAL_CAPTURE\n");finish(-1,out);return;}
   Method open=get(c,"nativeOpen",byte[].class,String.class,String.class),frame=get(c,"nativeFrame",int.class,int[].class,short[].class),exec=get(c,"nativeExecuted"),
      load=get(c,"nativeLoadSlot",int.class),save=get(c,"nativeSaveSlot",int.class),importSave=get(c,"nativeImportSave",byte[].class),exportSave=get(c,"nativeExportSave"),
      enable=get(c,"nativeRewindEnable",int.class),available=get(c,"nativeRewindAvailable"),rewind=get(c,"nativeRewindFrame",int.class,int[].class),flush=get(c,"nativeSave");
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
   Arrays.fill(pix,0xff0000ff);if((int)rewind.invoke(null,1,pix)!=1)throw new IllegalStateException("Rewind failed");
   long calls=(Long)exec.invoke(null);
   if(calls<=0)throw new IllegalStateException("No native calls");
   for(int color:pix)if(color!=0xffff0000)throw new IllegalStateException("Bad pixel after rewind");
   flush.invoke(null);
   if(!Arrays.equals(Files.readAllBytes(path.toPath()),second))throw new IllegalStateException("Rewind overwrote cartridge save");
   for(int i=0;i<180;i++)frame.invoke(null,0,pix,pcm);
   transportUi(c);
   out.putString("stream","PASS_ANDROID_INLINE_UI speed_plus_and_toggle=true rewind_hold_and_release=true PASS_ANDROID_FEATURES blocks="+blocks+" native_calls="+calls+" pixels="+pix.length+" flash_export=131072 wrong_size_rejected=true state_load_preserved_sav=true rewind_preserved_sav=true\n");
   finish(-1,out);
  }catch(Throwable e){Throwable z=e.getCause()==null?e:e.getCause();out.putString("stream","FAIL_ANDROID_FEATURES "+z.toString()+"\n");finish(0,out);}
 }
}
