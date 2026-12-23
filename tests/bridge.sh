#!/bin/bash
# Host integration test. Exercise the exact JNI signatures with strided YUV.
set -eu
cargo build --release --locked
mkdir -p build/bridge
cd build/bridge
{
 echo 'package app.mochimo; import java.nio.*; import java.io.*; final class Render {'
 grep 'private static native' ../../java/app/mochimo/Render.java
 cat <<'JAVA'
 public static void main(String[] args) throws Exception {
  System.loadLibrary("mochimo");
  boolean clean=args.length>0;
  long id=clean?create(320,180,24,1,3,0.65f):create(320,180,60,2,1,0.65f);
  ByteBuffer plane=ByteBuffer.allocateDirect(336*180);
  byte[] bytes=new byte[320*180];
  DataInputStream input=new DataInputStream(System.in);
  int seen=0,dups=0;
  for(int frame=0;frame<=24;frame++){
   if(frame<24)for(int p=0;p<3;p++){
    int s=p==0?1:2,w=320/s;
    input.readFully(bytes,0,w*180/s);
    for(int i=0;i<w*180/s;i++)plane.put(i/w*336+(i%w)*s,bytes[i]);
    if(!copyPlane(id,p,plane,336,s,false))throw new AssertionError();
   }
   dups=submit(id,frame*1000000L/24,frame==24);
   long pts;
   while((pts=next(id))>=0){
    if(!clean&&pts!=seen*1000000L/60)throw new AssertionError(); seen++;
    for(int p=0;p<3;p++){
     int s=p==0?1:2,w=320/s;
     if(!copyPlane(id,p,plane,336,s,true))throw new AssertionError();
     for(int i=0;i<w*180/s;i++)bytes[i]=plane.get(i/w*336+(i%w)*s);
     System.out.write(bytes,0,w*180/s);
    }
   }
  }
  System.out.flush();dropEngine(id);
  System.err.println(dups+" repeats, "+seen+" output frames");
  if(dups!=12||seen!=(clean?12:120))throw new AssertionError();
 }
}
JAVA
} > Render.java
javac -d . Render.java
ffmpeg -loglevel error -y -f lavfi -i testsrc2=size=320x180:rate=12:duration=1 -vf fps=24 -f rawvideo input.yuv
java -Djava.library.path=../../target/release app.mochimo.Render <input.yuv >output.yuv
ffmpeg -loglevel error -y -f rawvideo -pix_fmt yuv420p -s 320x180 -r 60 -i output.yuv -c:v libx264 test.mp4
ffprobe -v error -show_entries stream=nb_frames,duration,r_frame_rate test.mp4

java -Djava.library.path=../../target/release app.mochimo.Render cleanup <input.yuv >clean.yuv
python3 - <<'PY'
size=320*180*3//2
original=open('input.yuv','rb').read()
expected=b''.join(original[i:i+size] for i in range(0,len(original),size*2))
assert open('clean.yuv','rb').read()==expected
print('Cleanup preserved every retained YUV frame byte for byte.')
PY
