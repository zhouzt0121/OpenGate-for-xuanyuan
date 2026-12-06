package cn.opengatelab.camera;

import android.media.*;
import android.content.Context;
import android.util.Pair;
import android.os.SystemClock;
import android.os.Bundle;
import android.view.Surface;
import org.json.*;
import java.io.FileDescriptor;
import java.nio.ByteBuffer;
import java.util.*;

/** Encodes the supplied surface without adding a LUT or changing frame timing. */
final class VideoEncoder {
    static final int SDR=0, HLG=1, DOLBY=2;
    private MediaCodec video, audio;
    private MediaMuxer muxer;
    private AudioRecord microphone;
    Surface surface;
    private Thread videoDrain, audioDrain, microphoneThread, microphoneCapture;
    private final java.util.concurrent.ArrayBlockingQueue<PcmBlock> microphoneQueue=new java.util.concurrent.ArrayBlockingQueue<>(96);
    private volatile boolean microphoneCaptureDone;private volatile long capturedPcmFrames,maxHardwareReadLagFrames;private volatile int microphoneQueuePeak;
    private volatile boolean micRunning, released,recordingReady;private final long initializedAt=SystemClock.elapsedRealtime();private volatile long audioStartAt,firstAudioAt,videoArmedAt,videoAcceptedAt;
    private volatile String error="";
    private final Object lock=new Object();
    private MediaFormat videoFormat, audioFormat;
    private boolean muxerStarted, withAudio;
    private int videoTrack=-1,audioTrack=-1,videoFrames,audioPackets,ptsCorrections;
    private volatile long minimumStartCameraUs=-1;private volatile long audioClockBase=-1;private volatile long videoBase=-1, cameraClockBase=-1;private long lastVideo=-1,lastAudio=-1;
    private volatile boolean commonClock=true;private boolean videoEnded;private final int targetFps;private int requestedBitrate,requestedOperatingRate;private long videoBytes,directVideoPackets,directVideoBytes,copiedVideoPackets;
    private final ArrayDeque<Sample> audioTail=new ArrayDeque<>();
    private volatile boolean acceptVideo=true,waitForSync;private volatile long minimumVideoPts=-1;
    private final ArrayList<Sample> pending=new ArrayList<>();
    private String codecName;
    private final FrameMeter encodedMeter;
    private long pcmFrames,clippedSamples,differentSamples,totalSamples;
    private double leftPower,rightPower,crossPower;private volatile float leftPeak,rightPeak;
    private JSONObject audioDetails=new JSONObject();
    private static class PcmBlock {final byte[] data;final long pts;PcmBlock(byte[] d,long t){data=d;pts=t;}}
    boolean videoArmed(){return acceptVideo;}
    boolean hasVideo(){synchronized(lock){return muxerStarted&&videoFrames>0;}}
    double liveBitrateMbps(){synchronized(lock){return videoBytes>0&&lastVideo>=0?(double)videoBytes*8/(lastVideo+1000000L/targetFps):0;}}
    double liveFps(){return encodedMeter.fps();}long estimatedMissing(){return encodedMeter.missing();}
    float[] levels(){return new float[]{leftPeak,rightPeak};}
    String failure(){return error;}
    private static class Sample {
        final boolean video;final byte[] bytes;final long pts;final int flags;
        Sample(boolean v,byte[] b,long p,int f){video=v;bytes=b;pts=p;flags=f;}
    }
    // A resource hint, not the output frame rate. Verified on this exact ROM;
    // large Dolby frames otherwise lose output frames while capture stays at 30.
    static int operatingRate(int width,int height,int fps,int dynamic){
        return dynamic==DOLBY&&width==4096&&height==3072&&fps==30
            &&"pandora".equals(android.os.Build.DEVICE)&&android.os.Build.VERSION.INCREMENTAL.contains("OS4.0.5.0.XBLCNXM")?60:fps;
    }
    static MediaFormat format(int width,int height,int fps,int bitrate,int dynamic){
 return build(width,height,fps,bitrate,dynamic);
 }
 private static MediaFormat build(int width,int height,int fps,int bitrate,int dynamic){
        MediaFormat f=MediaFormat.createVideoFormat(dynamic==DOLBY?MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION:MediaFormat.MIMETYPE_VIDEO_HEVC,width,height);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE,bitrate);f.setInteger(MediaFormat.KEY_BITRATE_MODE,MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);f.setInteger(MediaFormat.KEY_FRAME_RATE,fps);
        f.setInteger(MediaFormat.KEY_PRIORITY,0);
        f.setFloat(MediaFormat.KEY_OPERATING_RATE,(float)operatingRate(width,height,fps,dynamic));
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);f.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);
        f.setInteger(MediaFormat.KEY_PROFILE,dynamic==DOLBY?MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt:dynamic==HLG?MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10:MediaCodecInfo.CodecProfileLevel.HEVCProfileMain);
        if(dynamic==DOLBY)f.setInteger(MediaFormat.KEY_LEVEL,width*height>3840*2160?MediaCodecInfo.CodecProfileLevel.DolbyVisionLevel8k30:MediaCodecInfo.CodecProfileLevel.DolbyVisionLevelUhd60);
        if(dynamic==DOLBY)if(featuresFor(MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION)!=null)f.setFeatureEnabled(MediaCodecInfo.CodecCapabilities.FEATURE_HdrEditing,true);
        f.setInteger(MediaFormat.KEY_COLOR_STANDARD,dynamic==SDR?MediaFormat.COLOR_STANDARD_BT709:MediaFormat.COLOR_STANDARD_BT2020);
        f.setInteger(MediaFormat.KEY_COLOR_TRANSFER,dynamic==SDR?MediaFormat.COLOR_TRANSFER_SDR_VIDEO:MediaFormat.COLOR_TRANSFER_HLG);
        f.setInteger(MediaFormat.KEY_COLOR_RANGE,MediaFormat.COLOR_RANGE_LIMITED);
        return f;
    }
    private static final java.util.concurrent.ConcurrentHashMap<String,String> encoderCache=new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String,String> featureCache=new java.util.concurrent.ConcurrentHashMap<>();
 private static MediaCodecInfo.CodecCapabilities featuresFor(String mime){
  if(featureCache.containsKey(mime))return null;
  for(MediaCodecInfo c:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
   if(!c.isEncoder()||!c.isHardwareAccelerated())continue;
   for(String type:c.getSupportedTypes())if(type.equalsIgnoreCase(mime))try{MediaCodecInfo.CodecCapabilities caps=c.getCapabilitiesForType(type);if(caps.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_HdrEditing)){featureCache.put(mime,c.getName());return caps;}}catch(Exception ignored){}
  }
  featureCache.put(mime,"");return null;
 }
 static boolean encodable(int width,int height,int fps,int bitrate,int dynamic){
  try{return width>0&&height>0&&fps>0&&findEncoder(format(width,height,fps,bitrate,dynamic))!=null;}catch(Exception ignored){return false;}
 }
 static String findEncoder(MediaFormat format){
        String key=format.toString(),cached=encoderCache.get(key);if(cached!=null)return cached;
        String mime=format.getString(MediaFormat.KEY_MIME);
        for(MediaCodecInfo c:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
            if(!c.isEncoder()||!c.isHardwareAccelerated())continue;
            for(String type:c.getSupportedTypes())if(type.equalsIgnoreCase(mime))try{
                MediaCodecInfo.CodecCapabilities caps=c.getCapabilitiesForType(type);
                if(caps.isFormatSupported(format)){encoderCache.put(key,c.getName());return c.getName();}
            }catch(Exception ignored){}
        }return null;
    }
    VideoEncoder(Context context,FileDescriptor fd,int width,int height,int fps,int bitrate,int dynamic,boolean sound,int rotation)throws Exception{
        withAudio=sound;targetFps=fps;requestedBitrate=bitrate;requestedOperatingRate=operatingRate(width,height,fps,dynamic);encodedMeter=new FrameMeter(fps);
        try{
            muxer=new MediaMuxer(fd,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);muxer.setOrientationHint(rotation);
            MediaFormat f=format(width,height,fps,bitrate,dynamic);codecName=findEncoder(f);
            if(codecName==null)throw new IllegalArgumentException("没有编码器支持此画幅、帧率与色彩组合");
            video=MediaCodec.createByCodecName(codecName);video.configure(f,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);surface=video.createInputSurface();video.start();
            if(sound){
                int min=AudioRecord.getMinBufferSize(48000,AudioFormat.CHANNEL_IN_STEREO,AudioFormat.ENCODING_PCM_24BIT_PACKED);
                if(min<=0)throw new IllegalStateException("设备未支持24位立体声采集");
                microphone=new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.CAMCORDER).setAudioFormat(new AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).setEncoding(AudioFormat.ENCODING_PCM_24BIT_PACKED).build()).setBufferSizeInBytes(Math.max(min*4,288000)).build();
                if(microphone.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException("立体声麦克风初始化失败");
                // Let CAMCORDER use the complete OEM array. Pinning a single logical input can remove array members.
                audioDetails.put("directionAccepted",microphone.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_UNSPECIFIED));audioDetails.put("wideFieldAccepted",microphone.setPreferredMicrophoneFieldDimension(-1));
                MediaFormat af=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,48000,2);af.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);af.setInteger(MediaFormat.KEY_BIT_RATE,576000);af.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT);af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,8192);
                audio=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);audio.configure(af,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);audioDetails.put("encoder",audio.getName());audioDetails.put("encoderInput",audio.getInputFormat().toString());audio.start();
            }
            videoDrain=new Thread(()->drain(video,true),"VideoMux");videoDrain.start();
            if(sound){audioDrain=new Thread(()->drain(audio,false),"AudioMux");audioDrain.start();}
        }catch(Exception e){release();throw e;}
    }
    void warmup(){acceptVideo=false;recordingReady=false;waitForSync=true;}
    private void armVideo(){if(acceptVideo)return;synchronized(lock){if(acceptVideo)return;videoArmedAt=SystemClock.elapsedRealtime();videoBase=-1;cameraClockBase=-1;minimumVideoPts=minimumStartCameraUs>0?minimumStartCameraUs:audioClockBase>0?audioClockBase:SystemClock.elapsedRealtimeNanos()/1000;acceptVideo=true;waitForSync=true;}Bundle sync=new Bundle();sync.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME,0);video.setParameters(sync);}
    void begin(long firstEligibleCameraNs){minimumStartCameraUs=firstEligibleCameraNs/1000+1;begin();}
    void begin(){recordingReady=true;if(!withAudio){armVideo();return;}prepareAudio();if(audioClockBase>0)armVideo();}
    void prepareAudio(){
        if(!withAudio||micRunning)return;
        audioStartAt=SystemClock.elapsedRealtime();micRunning=true;microphone.startRecording();
        microphoneThread=new Thread(()->{
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            long frames=0;SplittableRandom dither=new SplittableRandom();
            try{
                boolean routeChecked=false;
                while(!microphoneCaptureDone||!microphoneQueue.isEmpty()){
                    PcmBlock block=microphoneQueue.poll(100,java.util.concurrent.TimeUnit.MILLISECONDS);if(block==null)continue;
                    byte[] pcm=block.data;int frameCount=pcm.length/6;
                    if(!routeChecked){AudioRecordingConfiguration route=microphone.getActiveRecordingConfiguration();if(route!=null){audioDetails.put("hardwareFormat",route.getFormat().toString());audioDetails.put("clientFormat",route.getClientFormat().toString());if(route.getFormat().getSampleRate()!=48000||route.getFormat().getChannelCount()!=2||route.getFormat().getEncoding()!=AudioFormat.ENCODING_PCM_24BIT_PACKED)throw new IllegalStateException("系统未提供48kHz/24位双声道原声，已停止以免规格失实");JSONArray mics=new JSONArray();for(MicrophoneInfo m:microphone.getActiveMicrophones()){JSONObject j=new JSONObject();j.put("id",m.getId());j.put("channelMapping",m.getChannelMapping().toString());j.put("location",m.getLocation());j.put("directionality",m.getDirectionality());mics.put(j);}audioDetails.put("activeMicrophones",mics);AudioDeviceInfo routed=microphone.getRoutedDevice();audioDetails.put("routedDevice",routed==null?-1:routed.getId());if(routed!=null&&routed.getType()!=AudioDeviceInfo.TYPE_BUILTIN_MIC)throw new IllegalStateException("当前录音通路不是手机内置麦克风，请断开外接音频设备");routeChecked=true;}}
                    if(recordingReady&&!acceptVideo)armVideo();
                    byte[] aacPcm=new byte[frameCount*4];float lp=0,rp=0;
                    for(int k=0;k<frameCount;k++){
                        int l=pcm24(pcm,k*6),r=pcm24(pcm,k*6+3);double lf=l/8388608.0,rf=r/8388608.0;leftPower+=lf*lf;rightPower+=rf*rf;crossPower+=lf*rf;totalSamples++;if(l!=r)differentSamples++;if(Math.abs((long)l)>=8388000||Math.abs((long)r)>=8388000)clippedSamples++;lp=Math.max(lp,(float)Math.abs(lf));rp=Math.max(rp,(float)Math.abs(rf));
                        // TPDF dither for the AAC encoder's 16-bit PCM input.
                        int ls=Math.max(-32768,Math.min(32767,(int)Math.round(l/256.0+dither.nextDouble()-dither.nextDouble()))),rs=Math.max(-32768,Math.min(32767,(int)Math.round(r/256.0+dither.nextDouble()-dither.nextDouble())));int o=k*4;aacPcm[o]=(byte)ls;aacPcm[o+1]=(byte)(ls>>8);aacPcm[o+2]=(byte)rs;aacPcm[o+3]=(byte)(rs>>8);
                    }leftPeak=lp;rightPeak=rp;
                    int offset=0;while(offset<aacPcm.length){int index=audio.dequeueInputBuffer(20000);if(index<0){if(released)break;continue;}ByteBuffer input=audio.getInputBuffer(index);input.clear();int count=Math.min(input.remaining(),aacPcm.length-offset);count-=count%4;input.put(aacPcm,offset,count);long pts=block.pts+offset/4*1000000L/48000;audio.queueInputBuffer(index,0,count,pts,0);offset+=count;frames+=count/4;}pcmFrames=frames;
                }
                if(!routeChecked)throw new IllegalStateException("未能确认原声音频通路");int i=audio.dequeueInputBuffer(500000);if(i<0)throw new IllegalStateException("声音编码器未接收结束标记");audio.queueInputBuffer(i,0,0,Math.max(0,audioClockBase)+frames*1000000/48000,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            }catch(Exception e){if(!released)error="Audio: "+e;micRunning=false;try{int i=audio.dequeueInputBuffer(500000);if(i>=0)audio.queueInputBuffer(i,0,0,Math.max(0,audioClockBase)+frames*1000000/48000,MediaCodec.BUFFER_FLAG_END_OF_STREAM);}catch(Exception ignored){}}
        },"AudioProcessing");microphoneThread.start();
        microphoneCapture=new Thread(()->{
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            ByteBuffer raw=ByteBuffer.allocateDirect(6144);AudioTimestamp timestamp=new AudioTimestamp();long frames=0;
            try{while(micRunning){
                raw.clear();int n=microphone.read(raw,raw.capacity(),AudioRecord.READ_BLOCKING);
                if(n<=0){if(micRunning)throw new IllegalStateException("麦克风读取错误 "+n);break;}
                n-=n%6;byte[] pcm=new byte[n];raw.position(0);raw.get(pcm);int count=n/6;
                int timestampResult=microphone.getTimestamp(timestamp,AudioTimestamp.TIMEBASE_BOOTTIME);
                if(audioClockBase<0){audioClockBase=timestampResult==AudioRecord.SUCCESS?timestamp.nanoTime/1000-timestamp.framePosition*1000000/48000:SystemClock.elapsedRealtimeNanos()/1000-(frames+count)*1000000/48000;audioDetails.put("timestampAvailable",timestampResult==AudioRecord.SUCCESS);}
                if(timestampResult==AudioRecord.SUCCESS)maxHardwareReadLagFrames=Math.max(maxHardwareReadLagFrames,timestamp.framePosition-frames-count);
                if(firstAudioAt==0)firstAudioAt=SystemClock.elapsedRealtime();
                // The capture thread never waits for keyframes, file writes or the video muxer.
                if(!microphoneQueue.offer(new PcmBlock(pcm,audioClockBase+frames*1000000/48000)))throw new IllegalStateException("声音处理积压超过两秒，已停止录像");
                frames+=count;capturedPcmFrames=frames;microphoneQueuePeak=Math.max(microphoneQueuePeak,microphoneQueue.size());
            }}catch(Exception e){if(!released)error="AudioCapture: "+e;micRunning=false;}finally{microphoneCaptureDone=true;}
        },"MicrophoneCapture");microphoneCapture.start();
    }
    private static int pcm24(byte[] p,int o){return (p[o]&255)|((p[o+1]&255)<<8)|(p[o+2]<<16);}
    void cameraTimestamp(long nanos){synchronized(lock){if(cameraClockBase<0){cameraClockBase=nanos/1000;startMuxerIfReady();}}}
    private void drain(MediaCodec codec,boolean isVideo){
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        try{
            while(!released){
                int index=codec.dequeueOutputBuffer(info,20000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){synchronized(lock){if(isVideo)videoFormat=codec.getOutputFormat();else audioFormat=codec.getOutputFormat();startMuxerIfReady();}continue;}
                if(index<0)continue;
                try{
                    if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                        ByteBuffer b=codec.getOutputBuffer(index);b.position(info.offset);b.limit(info.offset+info.size);
                        synchronized(lock){
                            boolean accepted=!isVideo||acceptVideo&&info.presentationTimeUs>=minimumVideoPts&&(!waitForSync||(info.flags&MediaCodec.BUFFER_FLAG_KEY_FRAME)!=0);
                            if(accepted){
                                if(isVideo){waitForSync=false;if(videoBase<0){videoAcceptedAt=SystemClock.elapsedRealtime();videoBase=info.presentationTimeUs;commonClock=Math.abs(videoBase-SystemClock.elapsedRealtimeNanos()/1000)<60000000L;}startMuxerIfReady();}
                                // MediaMuxer consumes this buffer synchronously. Keep it owned
                                // until writeSampleData returns, then release in the outer finally.
                                // Audio tails and not-yet-ready tracks still need bounded copies.
                                if(isVideo&&muxerStarted){writeMuxerBuffer(true,b,info.presentationTimeUs,info.flags,info.offset,info.size);directVideoPackets++;directVideoBytes+=info.size;flushAudioTail(videoEnded);}
                                else{byte[] copy=new byte[info.size];b.get(copy);if(isVideo)copiedVideoPackets++;Sample sample=new Sample(isVideo,copy,info.presentationTimeUs,info.flags);if(!muxerStarted){pending.add(sample);if(pending.size()>512)throw new IllegalStateException("音视频轨道未就绪，停止以免无限缓冲");startMuxerIfReady();}else write(sample);}
                            }
                        }
                    }
                }finally{codec.releaseOutputBuffer(index,false);}
                if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break;
            }
        }catch(Exception e){if(!released)error=(isVideo?"Video: ":"Audio: ")+e;}finally{if(isVideo)synchronized(lock){videoEnded=true;if(muxerStarted&&!released)flushAudioTail(true);}}
    }
    private void startMuxerIfReady(){
        if(muxerStarted||videoFormat==null||(withAudio&&audioFormat==null)||videoBase<0||(withAudio&&!commonClock&&cameraClockBase<0))return;
        videoTrack=muxer.addTrack(videoFormat);if(withAudio)audioTrack=muxer.addTrack(audioFormat);muxer.start();muxerStarted=true;
        for(Sample s:pending)write(s);pending.clear();
    }
    private long normalized(Sample sample){return sample.video?sample.pts-videoBase:sample.pts-(commonClock?videoBase:cameraClockBase);}
    private void write(Sample sample){if(!sample.video){audioTail.addLast(sample);flushAudioTail(videoEnded);if(audioTail.size()>512)throw new IllegalStateException("画面供帧已停止，录音等待超时");return;}writeNow(sample);flushAudioTail(videoEnded);}
    private void flushAudioTail(boolean finished){long end=lastVideo+1000000L/targetFps;while(!audioTail.isEmpty()){Sample sample=audioTail.peekFirst();long pts=normalized(sample);if(!finished&&pts>lastVideo-100000L)break;audioTail.removeFirst();if(pts<0)continue;if(finished&&pts>=end)continue;writeNow(sample);}}
    private void writeNow(Sample s){
        writeMuxerBuffer(s.video,ByteBuffer.wrap(s.bytes),s.pts,s.flags,0,s.bytes.length);
    }
    private void writeMuxerBuffer(boolean isVideo,ByteBuffer bytes,long sourcePts,int flags,int offset,int size){
        long pts=sourcePts-(isVideo?videoBase:commonClock?videoBase:cameraClockBase);if(pts<0)return;long last=isVideo?lastVideo:lastAudio;if(pts<=last){pts=last+1;ptsCorrections++;}
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();info.set(offset,size,pts,flags);muxer.writeSampleData(isVideo?videoTrack:audioTrack,bytes,info);
        if(isVideo){lastVideo=pts;videoBytes+=size;videoFrames++;encodedMeter.add(pts*1000);}else{lastAudio=pts;audioPackets++;}
    }
    JSONObject finish()throws Exception{
        endAudioCapture();
        if(microphoneCapture!=null)microphoneCapture.join(1000);
        if(microphoneThread!=null)microphoneThread.join(3000);
        if(microphoneThread!=null&&microphoneThread.isAlive())error="声音处理结束超时";
        if(video!=null)video.signalEndOfInputStream();
        if(videoDrain!=null)videoDrain.join(7000);if(audioDrain!=null)audioDrain.join(3000);
        if(videoDrain!=null&&videoDrain.isAlive())error="视频编码结束超时";
        if(audioDrain!=null&&audioDrain.isAlive())error="声音编码结束超时";
        JSONObject report=new JSONObject();synchronized(lock){
            report.put("directMux",new JSONObject().put("videoPackets",directVideoPackets).put("videoBytes",directVideoBytes).put("copiedVideoPackets",copiedVideoPackets).put("policy","write codec-owned video buffer synchronously before release; bounded copies only before tracks ready and for audio tail"));report.put("startup",new JSONObject().put("audioStartMs",audioStartAt==0?0:audioStartAt-initializedAt).put("firstAudioMs",firstAudioAt==0?0:firstAudioAt-initializedAt).put("videoArmedMs",videoArmedAt==0?0:videoArmedAt-initializedAt).put("firstAcceptedVideoMs",videoAcceptedAt==0?0:videoAcceptedAt-initializedAt).put("minimumSourcePtsUs",minimumStartCameraUs));report.put("requestedOperatingRate",requestedOperatingRate);report.put("requestedFrameRate",targetFps);report.put("requestedBitrate",requestedBitrate);report.put("encodedVideoBytes",videoBytes);report.put("actualAverageVideoBitrate",Math.round(liveBitrateMbps()*1000000));report.put("encoder",codecName);report.put("encodedFps",videoFrames>1&&lastVideo>0?(videoFrames-1)*1e6/lastVideo:0);report.put("estimatedMissingFrames",encodedMeter.missing());report.put("maxVideoGapUs",encodedMeter.maxGapUs());
            if(withAudio){audioDetails.put("sampleRate",48000);audioDetails.put("channels",2);audioDetails.put("captureBits",24);audioDetails.put("encoderInputBits",16);audioDetails.put("aacRequestedBitrate",576000);audioDetails.put("aacFormat",audioFormat==null?"null":audioFormat.toString());audioDetails.put("pcmFrames",pcmFrames);audioDetails.put("capturedFrames",capturedPcmFrames);audioDetails.put("captureQueuePeak",microphoneQueuePeak);audioDetails.put("hardwareReadLagFramesMax",maxHardwareReadLagFrames);audioDetails.put("captureBufferFrames",microphone==null?0:microphone.getBufferSizeInFrames());audioDetails.put("nonIdenticalStereoFraction",totalSamples==0?0:(double)differentSamples/totalSamples);audioDetails.put("leftRms",totalSamples==0?0:Math.sqrt(leftPower/totalSamples));audioDetails.put("rightRms",totalSamples==0?0:Math.sqrt(rightPower/totalSamples));audioDetails.put("lrCorrelation",leftPower*rightPower>0?crossPower/Math.sqrt(leftPower*rightPower):0);audioDetails.put("clippedFrames",clippedSamples);report.put("audioCapture",audioDetails);}report.put("videoFrames",videoFrames);report.put("audioPackets",audioPackets);report.put("lastVideoPtsUs",lastVideo);report.put("lastAudioPtsUs",lastAudio);report.put("codecUsesBootClock",commonClock);report.put("cameraClockBaseUs",cameraClockBase);report.put("codecClockBaseUs",videoBase);report.put("audioClockBaseUs",audioClockBase);report.put("audioTailTrimmedToVideo",true);report.put("timestampCorrections",ptsCorrections);report.put("format",videoFormat==null?"null":videoFormat.toString());report.put("error",error);
            if(videoFormat!=null)for(String key:new String[]{MediaFormat.KEY_COLOR_STANDARD,MediaFormat.KEY_COLOR_TRANSFER,MediaFormat.KEY_COLOR_RANGE,MediaFormat.KEY_PROFILE,MediaFormat.KEY_LEVEL})if(videoFormat.containsKey(key))report.put(key,videoFormat.getInteger(key));
        }
        boolean valid=muxerStarted&&videoFrames>0&&(!withAudio||audioPackets>0);release();if(!valid)throw new IllegalStateException("没有成功编码的视频帧："+error);if(!error.isEmpty())throw new IllegalStateException(error);return report;
    }
    void endAudioCapture(){micRunning=false;if(microphone!=null)try{microphone.stop();}catch(Exception ignored){}}
    void release(){
        released=true;micRunning=false;
        if(microphone!=null)try{microphone.stop();}catch(Exception ignored){}
        if(microphoneCapture!=null&&Thread.currentThread()!=microphoneCapture)try{microphoneCapture.join(1000);}catch(Exception ignored){}
        if(microphoneThread!=null&&Thread.currentThread()!=microphoneThread)try{microphoneThread.join(1000);}catch(Exception ignored){}
        if(microphone!=null){ResourceCleanup.run(microphone::stop,microphone::release);microphone=null;}
        if(videoDrain!=null&&Thread.currentThread()!=videoDrain)try{videoDrain.join(1000);}catch(Exception ignored){}
        if(audioDrain!=null&&Thread.currentThread()!=audioDrain)try{audioDrain.join(1000);}catch(Exception ignored){}
        if(video!=null){ResourceCleanup.run(video::stop,video::release);video=null;}
        if(audio!=null){ResourceCleanup.run(audio::stop,audio::release);audio=null;}
        if(surface!=null){ResourceCleanup.run(surface::release);surface=null;}
        synchronized(lock){if(muxer!=null){try{if(muxerStarted)muxer.stop();}catch(Exception e){error="Muxer: "+e;}try{muxer.release();}catch(Exception ignored){}muxer=null;}}
    }
}
