package app.mochimo;

import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.util.Log;
import android.util.Range;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

final class Render {
    private static final String TAG = "MochiMoRender";
    static { System.loadLibrary("mochimo"); }
    private static native long create(int w,int h,int fps,int slow,int mode,float sensitivity);
    private static native void dropEngine(long id);
    private static native int submit(long id,long pts,boolean eos);
    private static native long next(long id);
    private static native boolean copyPlane(long id,int p,ByteBuffer data,int stride,int step,boolean output);

    private static native void setRepairLimit(long id,int ms);
    private static native void scanMode(long id);
    private static native int cutCount(long id);
    private static native void setAutoClean(long id,float thresh);
    private static native long flushClean(long id);
    private static native int cleanDropped(long id);
    private static native void setJellyMode(long id,int level);
    final Timeline timeline=new Timeline();
    final boolean scan,preview;
    private long start;
    private final long stop;
    final int limit,jellyMode;
    final float autoCleanThresh;
    File temp;
    Render(boolean scan,boolean preview,int startMs,int stopMs,int limit,float autoCleanThresh,int jellyMode){
        stop=stopMs==0?Long.MAX_VALUE:stopMs*1000L;
        this.scan=scan;this.preview=preview;this.start=startMs*1000L;this.limit=limit;
        this.autoCleanThresh=autoCleanThresh;this.jellyMode=jellyMode;
    }
    interface Progress { void update(int percent,int duplicates); }
    volatile boolean canceled;
    int duplicates,cuts,cleaned;
    boolean sound;
    String codecLabel="H.264";
    private int encColorFormat=MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
    private long engine;
    private MediaCodec decoder, encoder;
    private MediaMuxer mux;
    private boolean muxStarted;
    private int videoWritten;
    private final MediaExtractor video=new MediaExtractor(), audio=new MediaExtractor();
    private final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
    private int track=-1, audioTrack=-1, width,height;
    private long baseTime,audioStart, lastOutput, lastActivity;

    private void check() throws IOException {
        if(canceled) throw new CancellationException();
        if(android.os.SystemClock.elapsedRealtime()-lastActivity>90000)
            throw new IOException("Video codec stalled. Try another clip or a lower frame rate.");
    }
    private void active(){lastActivity=android.os.SystemClock.elapsedRealtime();}

    private void transferFromImage(Image image,boolean output) throws IOException {
        if(image==null || image.getFormat()!=ImageFormat.YUV_420_888)
            throw new IOException("This codec does not expose YUV frames.");
        Image.Plane[] planes=image.getPlanes();
        if(planes==null||planes.length<3)throw new IOException("Incomplete YUV planes.");
        Rect crop=image.getCropRect();
        int top=crop!=null?Math.max(0,crop.top)&~1:0;
        int left=crop!=null?Math.max(0,crop.left)&~1:0;
        if(crop!=null&&(crop.width()<width||crop.height()<height))
            throw new IOException("Unsupported frame crop");
        for(int i=0;i<3;i++){
            Image.Plane plane=planes[i];
            int row=plane.getRowStride(),pixel=plane.getPixelStride();
            ByteBuffer buf=plane.getBuffer();
            if(buf==null)throw new IOException("Null YUV buffer");
            int pos=(top>>(i==0?0:1))*row+(left>>(i==0?0:1))*pixel;
            if(pos<0||pos>=buf.capacity())throw new IOException("Invalid YUV offset");
            buf.position(pos);
            if(!copyPlane(engine,i,buf.slice(),row,pixel,output))
                throw new IOException("Unsupported YUV layout");
        }
    }

    // Fallback writer when a codec returns null from getInputImage() (common on older MTK/Exynos/SW encoders).
    private void writeInputBuffer(int index) throws IOException {
        Image img=null;
        try{
            img=encoder.getInputImage(index);
        }catch(Exception ignored){img=null;}
        if(img!=null){
            try{transferFromImage(img,true);return;}
            catch(Exception ignored){/* fall through to raw ByteBuffer path */}
        }
        ByteBuffer raw=encoder.getInputBuffer(index);
        if(raw==null)throw new IOException("Encoder input buffer unavailable.");
        raw.clear();
        int ySize=width*height, cSize=ySize/4;
        boolean semi=(encColorFormat==MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
        if(raw.capacity()<ySize+cSize*2)throw new IOException("Encoder buffer too small.");
        // Ensure direct buffer for copyPlane JNI.
        ByteBuffer direct=raw.isDirect()?raw:ByteBuffer.allocateDirect(ySize+cSize*2);
        direct.position(0);
        if(!copyPlane(engine,0,direct.slice(),width,1,true))
            throw new IOException("Failed writing Y plane");
        if(semi){
            direct.position(ySize);
            if(!copyPlane(engine,1,direct.slice(),width,2,true))
                throw new IOException("Failed writing U plane");
            direct.position(ySize+1);
            if(!copyPlane(engine,2,direct.slice(),width,2,true))
                throw new IOException("Failed writing V plane");
        }else{
            direct.position(ySize);
            if(!copyPlane(engine,1,direct.slice(),width/2,1,true))
                throw new IOException("Failed writing U plane");
            direct.position(ySize+cSize);
            if(!copyPlane(engine,2,direct.slice(),width/2,1,true))
                throw new IOException("Failed writing V plane");
        }
        if(direct!=raw){
            direct.position(0);direct.limit(ySize+cSize*2);
            raw.put(direct);
        }
    }

    private boolean drain(long timeout) throws IOException {
        int idx=encoder.dequeueOutputBuffer(info,timeout);
        if(idx==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
            if(!muxStarted){
                track=mux.addTrack(encoder.getOutputFormat());
                mux.start();
                muxStarted=true;
            }
        } else if(idx>=0){
            active();
            if(info.size>0 && (info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                if(!muxStarted){
                    track=mux.addTrack(encoder.getOutputFormat());
                    mux.start();
                    muxStarted=true;
                }
                ByteBuffer outBuf=encoder.getOutputBuffer(idx);
                if(outBuf!=null){
                    mux.writeSampleData(track,outBuf,info);
                    videoWritten++;
                }
            }
            encoder.releaseOutputBuffer(idx,false);
            return (info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
        }
        return false;
    }

    private void encode(long pts,boolean eos) throws IOException {
        int index;
        while((index=encoder.dequeueInputBuffer(4000))<0){check();drain(4000);}
        if(!eos) writeInputBuffer(index);
        encoder.queueInputBuffer(index,0,eos?0:width*height*3/2,pts,
            eos?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
        active();
        if(eos){while(!drain(10000))check();}
        else {lastOutput=pts;drain(0);}
    }

    // Sub-linear bitrate formula: crisp anime ink lines without exploding 90/120fps codec limits.
    private static int smartBitrate(int w,int h,int fps,boolean hevc,Range<Integer> range){
        double mult=hevc?0.30:0.42;
        long target=Math.round((double)w*h*Math.pow(Math.max(1,fps),0.72)*mult);
        long maxCap=hevc?28_000_000L:36_000_000L;
        int br=(int)Math.max(800_000L,Math.min(maxCap,target));
        if(range!=null){
            try{br=range.clamp(br);}catch(Exception ignored){}
        }
        return br;
    }

    private static int pickColorFormat(MediaCodecInfo.CodecCapabilities caps){
        int[] prefs={
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
        };
        for(int p:prefs){
            for(int c:caps.colorFormats){if(c==p)return p;}
        }
        return MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
    }

    private static boolean isSoftwareCodec(String name){
        String lower=name.toLowerCase(java.util.Locale.US);
        return lower.startsWith("omx.google.")||lower.startsWith("c2.android.");
    }

    private static final class EncCandidate {
        final String name, mime;
        final int configFps, colorFormat, bitrate;
        final boolean hevc;
        EncCandidate(String name,String mime,int configFps,int colorFormat,int bitrate,boolean hevc){
            this.name=name;this.mime=mime;this.configFps=configFps;
            this.colorFormat=colorFormat;this.bitrate=bitrate;this.hevc=hevc;
        }
    }

    // Multi-tier codec cascade fixes 90/120fps & mid-range MediaCodec crashes permanently.
    // Note: MP4 playback speed comes from frame PTS, so clamping KEY_FRAME_RATE still outputs TRUE 90/120fps!
    private MediaCodec openEncoder(MediaFormat src,int fps) throws IOException {
        List<EncCandidate> tier1=new ArrayList<>(); // HW AVC native rate
        List<EncCandidate> tier2=new ArrayList<>(); // HW HEVC native rate (supports 1080p120 on many mid-range SoCs)
        List<EncCandidate> tier3=new ArrayList<>(); // HW AVC clamped header rate (true PTS stays 90/120fps)
        List<EncCandidate> tier4=new ArrayList<>(); // HW HEVC clamped header rate
        List<EncCandidate> tier5=new ArrayList<>(); // SW AVC fallback (guaranteed on Android 10+)

        MediaCodecInfo[] infos=new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
        for(MediaCodecInfo ci:infos){
            if(!ci.isEncoder())continue;
            boolean sw=isSoftwareCodec(ci.getName());
            for(String mime:ci.getSupportedTypes()){
                boolean avc=mime.equalsIgnoreCase("video/avc");
                boolean hevc=mime.equalsIgnoreCase("video/hevc");
                if(!avc&&!hevc)continue;
                MediaCodecInfo.CodecCapabilities caps;
                try{caps=ci.getCapabilitiesForType(mime);}catch(Exception e){continue;}
                MediaCodecInfo.VideoCapabilities vc=caps.getVideoCapabilities();
                if(vc==null||!vc.isSizeSupported(width,height))continue;
                int cf=pickColorFormat(caps);
                int br=smartBitrate(width,height,fps,hevc,vc.getBitrateRange());
                boolean nativeRate=false;
                int maxRate=30;
                try{
                    nativeRate=vc.areSizeAndRateSupported(width,height,fps);
                    Range<Double> rr=vc.getSupportedFrameRatesFor(width,height);
                    if(rr!=null)maxRate=Math.max(15,(int)Math.floor(rr.getUpper()));
                }catch(Exception ignored){}
                int clampedFps=Math.max(15,Math.min(fps,maxRate));
                if(sw){
                    if(avc)tier5.add(new EncCandidate(ci.getName(),mime,Math.min(fps,60),cf,br,false));
                }else if(nativeRate){
                    if(avc)tier1.add(new EncCandidate(ci.getName(),mime,fps,cf,br,false));
                    else tier2.add(new EncCandidate(ci.getName(),mime,fps,cf,br,true));
                }else{
                    if(avc)tier3.add(new EncCandidate(ci.getName(),mime,clampedFps,cf,br,false));
                    else tier4.add(new EncCandidate(ci.getName(),mime,clampedFps,cf,br,true));
                }
            }
        }
        List<EncCandidate> all=new ArrayList<>();
        all.addAll(tier1);all.addAll(tier2);all.addAll(tier3);all.addAll(tier4);all.addAll(tier5);
        // Ultimate safety net if MediaCodecList omits capabilities.
        all.add(new EncCandidate(null,"video/avc",Math.min(fps,60),
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            smartBitrate(width,height,fps,false,null),false));

        Exception lastErr=null;
        for(EncCandidate c:all){
            MediaCodec codec=null;
            try{
                codec=c.name!=null?MediaCodec.createByCodecName(c.name):MediaCodec.createEncoderByType(c.mime);
                MediaFormat dst=MediaFormat.createVideoFormat(c.mime,width,height);
                dst.setInteger(MediaFormat.KEY_COLOR_FORMAT,c.colorFormat);
                dst.setInteger(MediaFormat.KEY_FRAME_RATE,c.configFps);
                dst.setInteger(MediaFormat.KEY_BIT_RATE,c.bitrate);
                dst.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
                for(String key:new String[]{MediaFormat.KEY_COLOR_STANDARD,MediaFormat.KEY_COLOR_RANGE,MediaFormat.KEY_COLOR_TRANSFER})
                    if(src.containsKey(key))dst.setInteger(key,src.getInteger(key));
                codec.configure(dst,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
                codec.start();
                encColorFormat=c.colorFormat;
                codecLabel=c.hevc?"HEVC":"H.264";
                Log.i(TAG,"Encoder ready: "+(c.name!=null?c.name:c.mime)+" "+width+"x"+height+
                    " cfgFps="+c.configFps+" outFps="+fps+" br="+c.bitrate+" cf="+c.colorFormat);
                return codec;
            }catch(Exception e){
                lastErr=e;
                Log.w(TAG,"Encoder candidate failed: "+c.name+" ("+c.mime+"@"+c.configFps+")",e);
                if(codec!=null)try{codec.release();}catch(Exception ignored){}
            }
        }
        throw new IOException("No encoder supports "+width+"×"+height+" at "+fps+" fps. Try a lower frame rate.",lastErr);
    }

    private void pump(long duration,int sourceFps,int fps,Progress progress) throws IOException {
        MediaCodec.BufferInfo frame=new MediaCodec.BufferInfo();
        boolean finished=false, sentEnd=false;
        long first=-1,prev=-1,delta=1000000/Math.max(1,sourceFps);
        int reported=-1;
        long boundary=Math.min(stop,duration>0?duration:Long.MAX_VALUE);
        if(preview)boundary=Math.min(boundary,start+2_000_000L);
        if(boundary<=start)throw new IOException("Set an earlier In point.");
        if(start>0)video.seekTo(baseTime+start,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        active();
        while(!finished){
            check();
            if(!sentEnd){
                int slot=decoder.dequeueInputBuffer(4000);
                if(slot>=0){
                    ByteBuffer inBuf=decoder.getInputBuffer(slot);
                    int size=inBuf!=null?video.readSampleData(inBuf,0):-1;
                    if(size<0){
                        decoder.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        sentEnd=true;
                    }else{
                        decoder.queueInputBuffer(slot,0,size,video.getSampleTime(),0);
                        video.advance();
                    }
                }
            }
            int idx=decoder.dequeueOutputBuffer(frame,8000);
            if(idx==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED||idx==MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED)continue;
            if(idx<0)continue;
            active();
            finished=(frame.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
            if(frame.size>0){
                long relative=frame.presentationTimeUs-baseTime;
                if(relative+500<start){decoder.releaseOutputBuffer(idx,false);continue;}
                if(relative>=boundary-500 && (stop!=Long.MAX_VALUE||preview)){decoder.releaseOutputBuffer(idx,false);break;}
                if(first<0){
                    first=frame.presentationTimeUs;
                    timeline.offset=Math.max(0,first-baseTime);
                    if(boundary!=Long.MAX_VALUE)duration=boundary-timeline.offset;
                }
                long pts=frame.presentationTimeUs-first;
                if(pts>prev){
                    if(prev>=0)delta=pts-prev;
                    prev=pts;
                    Image decImg=decoder.getOutputImage(idx);
                    transferFromImage(decImg,false);
                    decoder.releaseOutputBuffer(idx,false);
                    int old=duplicates;
                    duplicates=submit(engine,pts,false);
                    timeline.frames++;
                    timeline.record(pts,duplicates>old);
                    long stamp;
                    while((stamp=next(engine))>=0){check();emitFrame(stamp);}
                    int percent=(int)Math.min(99,pts*100/Math.max(1,duration));
                    if(reported!=percent){reported=percent; progress.update(percent,duplicates);}
                    continue;
                }
            }
            decoder.releaseOutputBuffer(idx,false);
        }
        if(prev<0)throw new IOException("No readable frames in this range. Try moving the In point earlier.");
        long end=duration>prev && duration-prev<1000000 ? duration:prev+Math.max(1,delta);
        timeline.record(end,false);
        cuts=cutCount(engine);
        if(scan)return;
        submit(engine,end,true);
        long stamp;
        while((stamp=next(engine))>=0){check();emitFrame(stamp);}
        if(autoCleanThresh>0f){
            long tail=flushClean(engine);
            if(tail>=0){check();encode(tail,false);}
            cleaned=cleanDropped(engine);
        }
        cuts=cutCount(engine);
        encode(lastOutput+1000000/fps,true);
        if(videoWritten==0)throw new IOException("No video frames were encoded. Try another clip or frame rate.");
        if(sound&&muxStarted){
            ByteBuffer buf=ByteBuffer.allocateDirect(1024*1024);
            audioStart+=timeline.offset;
            if(timeline.offset>0)audio.seekTo(audioStart,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            long lastAudioPts=-1;
            while(audio.getSampleTime()>=0){
                check();
                long t=audio.getSampleTime()-audioStart;
                if(t<0){audio.advance();active();continue;}
                if(t>=end)break;
                long sampleSize=audio.getSampleSize();
                if(sampleSize>buf.capacity()&&sampleSize<=8*1024*1024){
                    buf=ByteBuffer.allocateDirect((int)sampleSize+65536);
                }
                int size=audio.readSampleData(buf,0);
                if(size<0)break;
                if(t<=lastAudioPts)t=lastAudioPts+1;
                lastAudioPts=t;
                info.set(0,size,t,MediaCodec.BUFFER_FLAG_KEY_FRAME);
                mux.writeSampleData(audioTrack,buf,info);
                audio.advance();active();
            }
        }
        if(muxStarted)mux.stop();
    }

    private void emitFrame(long stamp) throws IOException {
        encode(stamp,false);
    }

    private static final int YUV=MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
    Uri run(Context ctx,Uri input,int fps,int slow,int mode,float sensitivity,boolean keepAudio,Progress progress) throws Exception {

        boolean success=false;

        try{
            video.setDataSource(ctx,input,null);
            MediaFormat src=null;
            int a=-1;
            for(int i=0;i<video.getTrackCount();i++){
                MediaFormat f=video.getTrackFormat(i);
                String mime=f.getString(MediaFormat.KEY_MIME);
                if(mime!=null&&mime.startsWith("video/")&&src==null){src=f;video.selectTrack(i);}
                if("audio/mp4a-latm".equals(mime)&&a<0)a=i;
            }
            if(src==null)throw new IOException("Choose a file with a video track");
            baseTime=Math.max(0,video.getSampleTime());
            width=src.getInteger("width"); height=src.getInteger("height");
            if(width<16||height<16||(width|height)%2!=0||(long)width*height>4096L*2160)
                throw new IOException("Use even dimensions up to 4K");
            long duration=src.containsKey(MediaFormat.KEY_DURATION)?src.getLong(MediaFormat.KEY_DURATION):0L;
            int rotation=src.containsKey(MediaFormat.KEY_ROTATION)?src.getInteger(MediaFormat.KEY_ROTATION):0;

            int original=30;
            if(src.containsKey(MediaFormat.KEY_FRAME_RATE)){
                try{original=src.getInteger(MediaFormat.KEY_FRAME_RATE);}
                catch(ClassCastException ignored){original=Math.round(src.getFloat(MediaFormat.KEY_FRAME_RATE));}
            }
            int transfer=src.containsKey(MediaFormat.KEY_COLOR_TRANSFER)?src.getInteger(MediaFormat.KEY_COLOR_TRANSFER):0;
            if(transfer>=6)throw new IOException("Convert HDR footage to SDR first");
            src.setInteger(MediaFormat.KEY_ROTATION,0);
            src.setInteger(MediaFormat.KEY_COLOR_FORMAT,YUV);
            decoder=MediaCodec.createDecoderByType(src.getString(MediaFormat.KEY_MIME));
            decoder.configure(src,null,null,0);
            if(mode==3){fps=Math.min(240,Math.max(1,original));slow=1;}
            timeline.stretch=slow;timeline.fps=fps;timeline.sourceFps=Math.max(1,original);timeline.cut=mode>=2;
            engine=create(width,height,fps,slow,scan?1:mode,sensitivity);
            setRepairLimit(engine,limit);
            if(!scan&&mode!=3){
                setJellyMode(engine,jellyMode);
                if(autoCleanThresh>0f)setAutoClean(engine,autoCleanThresh);
            }
            if(scan){
                scanMode(engine);decoder.start();
                pump(duration,original,fps,progress);
                return null;
            }
            encoder=openEncoder(src,fps);
            decoder.start();
            temp=File.createTempFile(preview?"sample-":"render-",".mp4",ctx.getCacheDir());
            mux=new MediaMuxer(temp.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            mux.setOrientationHint(rotation);
            if(!preview&&keepAudio&&slow==1&&mode<2&&a>=0){
                try{
                    audio.setDataSource(ctx,input,null);audio.selectTrack(a);
                    audioStart=audio.getSampleTime();
                    if(audioStart>=0){audioTrack=mux.addTrack(audio.getTrackFormat(a));sound=true;}
                }catch(Exception ignored){sound=false;}
            }
            pump(duration,original,fps,progress);
            mux.release();mux=null;
            if(canceled)throw new CancellationException();
            success=true;
            return Uri.fromFile(temp);
        }finally{
            if(engine!=0){dropEngine(engine);engine=0;}
            if(decoder!=null)try{decoder.release();}catch(Exception ignored){}
            if(encoder!=null)try{encoder.release();}catch(Exception ignored){}
            try{video.release();}catch(Exception ignored){}
            try{audio.release();}catch(Exception ignored){}
            if(mux!=null)try{mux.release();}catch(Exception ignored){}
            if(!success&&temp!=null)temp.delete();
        }
    }
}
