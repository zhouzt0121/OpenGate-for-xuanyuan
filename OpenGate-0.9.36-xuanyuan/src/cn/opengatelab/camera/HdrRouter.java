package cn.opengatelab.camera;
import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.*;
import android.view.Surface;
import org.json.*;
import java.nio.*;
import java.util.concurrent.CountDownLatch;
/** Persistent 10-bit HLG encoder input; each captured frame is submitted at most once. */
final class HdrRouter {
    private final HandlerThread thread=new HandlerThread("HLG-Router",android.os.Process.THREAD_PRIORITY_DISPLAY);
    private final Handler gl;
    private EGLDisplay display;
    private EGLContext context;
    private EGLSurface encoderWindow,temp,previewWindow,rearWindow,analysisWindow;
    interface Analysis {boolean wanted();void image(byte[] rgba,int width,int height,long timestamp);default int zebraPercent(){return 0;}}
    static final class ColorFrame {final byte[] rgba;final int width,height;final long timestamp;ColorFrame(byte[] b,int w,int h,long t){rgba=b;width=w;height=h;timestamp=t;}}
    private volatile java.util.function.Consumer<ColorFrame> colorSnapshot;
    void colorSnapshot(java.util.function.Consumer<ColorFrame> listener){colorSnapshot=listener;}
    private volatile Analysis analysis;private long lastAnalysis;private long analysisFrames,analysisMaxNanos;private final int analysisWidth=320;private int analysisHeight,analysisPbo,analysisSource;private long analysisFence,analysisTimestamp;
    void analysis(Analysis value){analysis=value;}
    private void analyze(int index,long timestamp){Analysis listener=analysis;if(listener==null&&colorSnapshot==null)return;long start=System.nanoTime();try{
        if(analysisFence!=0){int status=GLES30.glClientWaitSync(analysisFence,0,0);if(status==GLES30.GL_ALREADY_SIGNALED||status==GLES30.GL_CONDITION_SATISFIED){GLES30.glDeleteSync(analysisFence);analysisFence=0;GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER,analysisPbo);if(index==analysisSource&&((listener!=null&&listener.wanted())||colorSnapshot!=null)){ByteBuffer mapped=(ByteBuffer)GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER,0,analysisWidth*analysisHeight*4,GLES30.GL_MAP_READ_BIT);if(mapped==null)throw new IllegalStateException("analysis map");byte[] rgba=new byte[analysisWidth*analysisHeight*4];mapped.get(rgba);GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER);java.util.function.Consumer<ColorFrame> snapshot=colorSnapshot;if(snapshot!=null){colorSnapshot=null;snapshot.accept(new ColorFrame(rgba,analysisWidth,analysisHeight,analysisTimestamp));}if(listener!=null&&listener.wanted()){listener.image(rgba,analysisWidth,analysisHeight,analysisTimestamp);analysisFrames++;}}GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER,0);}else if(status==GLES30.GL_WAIT_FAILED){GLES30.glDeleteSync(analysisFence);analysisFence=0;throw new IllegalStateException("analysis fence");}}
        if(analysisFence!=0||((listener==null||!listener.wanted())&&colorSnapshot==null)||timestamp-lastAnalysis<60000000L)return;
        lastAnalysis=timestamp;if(analysisWindow==null){analysisHeight=Math.max(2,Math.round(analysisWidth*(float)height/width));analysisWindow=EGL14.eglCreatePbufferSurface(display,config,new int[]{EGL14.EGL_WIDTH,analysisWidth,EGL14.EGL_HEIGHT,analysisHeight,EGL14.EGL_NONE},0);if(analysisWindow==EGL14.EGL_NO_SURFACE)throw new IllegalStateException("analysis pbuffer");int[] buffers=new int[1];GLES30.glGenBuffers(1,buffers,0);analysisPbo=buffers[0];GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER,analysisPbo);GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER,analysisWidth*analysisHeight*4,null,GLES30.GL_STREAM_READ);GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER,0);}
        draw(analysisWindow,index,0,false,timestamp);GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER,analysisPbo);GLES30.glReadPixels(0,0,analysisWidth,analysisHeight,GLES30.GL_RGBA,GLES30.GL_UNSIGNED_BYTE,0);GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER,0);if(GLES30.glGetError()!=GLES30.GL_NO_ERROR)throw new IllegalStateException("analysis read");analysisFence=GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE,0);analysisSource=index;analysisTimestamp=timestamp;GLES30.glFlush();
      }catch(Exception ex){GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER,0);try{diagnostics.put("trackingAnalysisError",ex.toString());}catch(Exception ignored){}}finally{analysisMaxNanos=Math.max(analysisMaxNanos,System.nanoTime()-start);}}
    private final RotationMotion previewMotion=new RotationMotion(),rearMotion=new RotationMotion();
    private int fixedPrimaryAngle=-1;private int rearRotation,previewRotation;private Surface rearTarget;
    private boolean mirrorFront,mirrorRearCapture,mirrorRear=true;private volatile boolean rearVisible;private volatile java.util.function.Consumer<String> monitorFailure;private long rearDraws,lastRearTimestamp,rearRenderNanos,rearMaxRenderNanos;
    private EGLConfig config;
    private final SurfaceTexture[] textures=new SurfaceTexture[2];
    private final Surface[] inputs=new Surface[2];
    private final int[] ids=new int[2];
    private final FloatBuffer vertices=ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private volatile long latestReadyTimestampNs;private volatile int initialReadyFrames;private final long[] stageTotalNs=new long[5],stageMaxNs=new long[5],stageCount=new long[5];
    private DrawBindings sourceBindings,noiseBindings;private int program,width,height,noiseCopyProgram,noiseWidth,noiseHeight;private final boolean hdr;private volatile boolean noiseRequested;private boolean noiseFrameReady;private TemporalNoiseReducer noise;private final JSONArray noiseChanges=new JSONArray();
    private final FrameMeter[] sourceMeters={
        new FrameMeter(30),new FrameMeter(30)
    }
    ;
    private long draws,totalRenderNanos,maxRenderNanos;
    private volatile int active;
    private volatile boolean enabled,closed,primaryVisible=true;
    private long primaryDraws,primarySkipped;
    private volatile String error="";
    private final float[] tex=new float[16],mvp=new float[16];
    private final JSONObject diagnostics=new JSONObject();
    private final JSONArray changes=new JSONArray();
    private long requestedSwitch,lastPts;
    private java.util.function.LongConsumer timestampListener;
    HdrRouter(Surface encoded,int w,int h,boolean hdr)throws Exception{
        width=w;
        height=h;this.hdr=hdr;
        thread.start();
        gl=new Handler(thread.getLooper());
        CountDownLatch ready=new CountDownLatch(1);
        gl.post(()->{
            try{
                init(encoded,hdr);
            }
            catch(Exception e){
                error=e.toString();
            }
            finally{
                ready.countDown();
            }
        }
        );
        try{if(!ready.await(5,java.util.concurrent.TimeUnit.SECONDS)){release();throw new IllegalStateException("10位图像路由初始化超时");}}catch(InterruptedException interrupted){release();Thread.currentThread().interrupt();throw interrupted;}
        if(!error.isEmpty()){
            release();
            throw new IllegalStateException(error);
        }
    }
    void displays(Surface preview,Surface rear,int rotation)throws Exception{
        CountDownLatch ready=new CountDownLatch(1);
        gl.post(()->{
            try{
                int[] attrs=diagnostics.optBoolean("hdr")?new int[]{
                    0x309D,0x3540,EGL14.EGL_NONE
                }
                :new int[]{
                    EGL14.EGL_NONE
                }
                ;previewWindow=EGL14.eglCreateWindowSurface(display,config,preview,attrs,0);if(previewWindow==EGL14.EGL_NO_SURFACE)throw new IllegalStateException("主屏HDR监看创建失败");if(rear!=null){
                    rearWindow=EGL14.eglCreateWindowSurface(display,config,rear,attrs,0);if(rearWindow==EGL14.EGL_NO_SURFACE)throw new IllegalStateException("背屏HDR监看创建失败");
                }
                rearRotation=rotation;if(rear!=null)rearMotion.snap(rotation,SystemClock.uptimeMillis());rearTarget=rear;rearVisible=rear!=null;
            }
            catch(Exception e){
                error=e.toString();
            }
            finally{
                ready.countDown();
            }
        }
        );
        if(!ready.await(4,java.util.concurrent.TimeUnit.SECONDS)||!error.isEmpty())throw new IllegalStateException("HDR监看初始化失败 "+error);
    }
    boolean inputReadyForRecording(){return initialReadyFrames>=3;}
    long latestReadyTimestamp(){return latestReadyTimestampNs;}
    private void stage(int index,long start){long n=System.nanoTime()-start;stageTotalNs[index]+=n;stageMaxNs[index]=Math.max(stageMaxNs[index],n);stageCount[index]++;}
    Surface input(int index){
        return inputs[index];
    }
    void noiseReduction(boolean value){if(closed)return;noiseRequested=value;gl.post(()->{noiseFrameReady=false;if(noise!=null)noise.reset();try{noiseChanges.put(new JSONObject().put("requested",value).put("sourceTimestampNs",lastPts).put("elapsedRealtimeNs",SystemClock.elapsedRealtimeNanos()));}catch(Exception ignored){}});}
    void inputSize(int index,int w,int h)throws Exception{CountDownLatch ready=new CountDownLatch(1);gl.post(()->{textures[index].setDefaultBufferSize(w,h);ready.countDown();});if(!ready.await(3,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("采集缓冲配置超时");}
    String failure(){
        return error;
    }
    void timestamps(java.util.function.LongConsumer listener){
        timestampListener=listener;
    }
    void stopEncoding(){
        CountDownLatch done=new CountDownLatch(1);
        gl.post(()->{
            enabled=false;done.countDown();
        }
        );
        try{
            if(!done.await(2,java.util.concurrent.TimeUnit.SECONDS))error="结束图像提交超时";
        }
        catch(InterruptedException e){
            Thread.currentThread().interrupt();
        }
    }
    // Submit the very first encoder frame only after the camera/color barrier.
    // Feeding discarded warmup frames can consume the first keyframe and make
    // a later sync request wait for the next one-second GOP.
    void startEncoding(Runnable arm,java.util.function.BooleanSupplier armed){gl.post(()->{if(closed)return;try{arm.run();awaitEncodingArm(armed);}catch(Exception e){error=e.toString();}});}
    private void awaitEncodingArm(java.util.function.BooleanSupplier armed){if(closed)return;if(armed.getAsBoolean())enabled=true;else gl.postDelayed(()->awaitEncodingArm(armed),5);}
    void enable(){
        gl.post(()->enabled=true);
    }
    void fixedPrimary(int angle){gl.post(()->fixedPrimaryAngle=angle);}
    void orientation(int imageAngle,int monitorAngle){gl.post(()->{previewRotation=(imageAngle+360)%360;rearRotation=(monitorAngle+360)%360;previewMotion.target(previewRotation,SystemClock.uptimeMillis());if(rearWindow!=null)rearMotion.snap(rearRotation,SystemClock.uptimeMillis());try{diagnostics.put("presentationRotation",previewRotation);diagnostics.put("rearRotation",rearRotation);}catch(Exception ignored){}});}
    void primaryVisible(boolean value){primaryVisible=value;}
    void monitorErrors(java.util.function.Consumer<String> listener){monitorFailure=listener;}
    void suspendRear(){rearVisible=false;}
    private void clearRear(){rearVisible=false;lastRearTimestamp=0;if(rearWindow!=null){makeCurrent(temp);EGL14.eglDestroySurface(display,rearWindow);rearWindow=null;rearTarget=null;}}
    void rear(Surface surface,int angle,java.util.function.Consumer<Boolean> result){if(surface==null)rearVisible=false;gl.post(()->{boolean ok=true;try{rearRotation=angle;if(surface!=rearTarget){clearRear();if(surface!=null){int[] attrs=diagnostics.optBoolean("hdr")?new int[]{0x309D,0x3540,EGL14.EGL_NONE}:new int[]{EGL14.EGL_NONE};rearWindow=EGL14.eglCreateWindowSurface(display,config,surface,attrs,0);if(rearWindow==EGL14.EGL_NO_SURFACE){rearWindow=null;throw new IllegalStateException("背屏监看创建失败");}rearTarget=surface;rearMotion.snap(angle,SystemClock.uptimeMillis());}}else if(surface!=null)rearMotion.snap(angle,SystemClock.uptimeMillis());rearVisible=surface!=null&&rearWindow!=null;}catch(Exception e){ok=false;try{diagnostics.put("rearMonitorError",e.toString());}catch(Exception ignored){}}if(result!=null)result.accept(ok);});}
    void rearRotation(int value){
        gl.post(()->{rearRotation=value;if(rearWindow!=null)rearMotion.snap(value,SystemClock.uptimeMillis());});
    }
    void mirrorRear(boolean value){gl.post(()->{mirrorRear=value;try{diagnostics.put("rearMirror",value);diagnostics.put("rearMirrorPolicy","mirror relative to primary viewing orientation, monitor only");}catch(Exception ignored){}});}
    void mirrorRearCapture(boolean enabled) {
        gl.post(() -> {
            mirrorRearCapture = enabled;
            try { diagnostics.put("rearCaptureMirror", enabled); } catch (Exception ignored) {}
        });
    }

    void mirrorFront(boolean enabled){
        gl.post(()->{
            mirrorFront=enabled;try{
                diagnostics.put("frontMirror",enabled);
            }
            catch(Exception ignored){
            }
        }
        );
    }
    void select(int index){
        gl.post(()->{
            if(active!=index){
                active=index;requestedSwitch=lastPts==0?0:SystemClock.elapsedRealtimeNanos();
            }
        }
        );
    }
    JSONObject report(){
        try{
            diagnostics.put("source0Fps",sourceMeters[0].fps());diagnostics.put("source1Fps",sourceMeters[1].fps());diagnostics.put("source0MinGapUs",sourceMeters[0].minGapUs());diagnostics.put("source1MinGapUs",sourceMeters[1].minGapUs());diagnostics.put("source0Frames",sourceMeters[0].count());
            diagnostics.put("source1Frames",sourceMeters[1].count());
            diagnostics.put("source0MaxGapUs",sourceMeters[0].maxGapUs());
            diagnostics.put("source1MaxGapUs",sourceMeters[1].maxGapUs());
            diagnostics.put("primaryPreviewVisible",primaryVisible);diagnostics.put("primaryDraws",primaryDraws);diagnostics.put("primarySkippedFrames",primarySkipped);diagnostics.put("draws",draws);diagnostics.put("rearDraws",rearDraws);diagnostics.put("previewRotationTransitionMs",RotationMotion.DURATION_MS);diagnostics.put("rearPreviewTargetFps",30);diagnostics.put("rearMeanRenderMs",rearDraws==0?0:rearRenderNanos/1e6/rearDraws);diagnostics.put("rearMaxRenderMs",rearMaxRenderNanos/1e6);
            diagnostics.put("trackingAnalysisFrames",analysisFrames);diagnostics.put("trackingAnalysisMaxMs",analysisMaxNanos/1e6);diagnostics.put("meanRenderMs",draws==0?0:totalRenderNanos/1e6/draws);
            JSONObject stages=new JSONObject();String[] stageNames={"inputAcquire","noise","encoderSubmit","primaryPreview","rearPreview"};for(int k=0;k<5;k++)stages.put(stageNames[k],new JSONObject().put("samples",stageCount[k]).put("meanMs",stageCount[k]==0?0:stageTotalNs[k]/1e6/stageCount[k]).put("maxMs",stageMaxNs[k]/1e6));diagnostics.put("renderStages",stages);diagnostics.put("initialReadyFrames",initialReadyFrames);diagnostics.put("maxRenderMs",maxRenderNanos/1e6);diagnostics.put("softwareNoiseRequested",noiseRequested);diagnostics.put("softwareNoiseChanges",noiseChanges);if(noise!=null){diagnostics.put("softwareNoise",noise.report());diagnostics.put("noiseSampling",new JSONObject().put("bufferWidth",noiseWidth).put("bufferHeight",noiseHeight).put("nativeEncoderCopy",true).put("policy","transformed-axis native sample grid; texelFetch for encoder; linear filtering for monitors"));}
        }
        catch(Exception ignored){
        }
        return diagnostics;
    }
    private void init(Surface surface,boolean hdr)throws Exception{
        display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version=new int[2];
        if(!EGL14.eglInitialize(display,version,0,version,1))throw new IllegalStateException("EGL initialization");
        String extensions=EGL14.eglQueryString(display,EGL14.EGL_EXTENSIONS);
        if(hdr&&!extensions.contains("EGL_EXT_gl_colorspace_bt2020_hlg"))throw new IllegalStateException("GPU未开放HLG色彩空间，禁止降成SDR");
        int[] attrs={
            EGL14.EGL_RED_SIZE,hdr?10:8,EGL14.EGL_GREEN_SIZE,hdr?10:8,EGL14.EGL_BLUE_SIZE,hdr?10:8,EGL14.EGL_ALPHA_SIZE,hdr?2:8,EGL14.EGL_RENDERABLE_TYPE,EGLExt.EGL_OPENGL_ES3_BIT_KHR,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT|EGL14.EGL_PBUFFER_BIT,EGL14.EGL_NONE
        }
        ;
        EGLConfig[] configs=new EGLConfig[1];
        int[] count=new int[1];
        if(!EGL14.eglChooseConfig(display,attrs,0,configs,0,1,count,0)||count[0]<1)throw new IllegalStateException("没有真正的10位EGL配置");
        config=configs[0];
        context=EGL14.eglCreateContext(display,config,EGL14.EGL_NO_CONTEXT,new int[]{
            EGL14.EGL_CONTEXT_CLIENT_VERSION,3,EGL14.EGL_NONE
        }
        ,0);
        temp=EGL14.eglCreatePbufferSurface(display,config,new int[]{
            EGL14.EGL_WIDTH,1,EGL14.EGL_HEIGHT,1,EGL14.EGL_NONE
        }
        ,0);
        makeCurrent(temp);
        String glExtensions=GLES30.glGetString(GLES30.GL_EXTENSIONS);
        if(hdr&&!glExtensions.contains("GL_EXT_YUV_target"))throw new IllegalStateException("GPU未开放10位YUV采样，禁止8位中转");
        if(surface!=null){
        encoderWindow=EGL14.eglCreateWindowSurface(display,config,surface,hdr?new int[]{
            0x309D,0x3540,EGL14.EGL_NONE
        }
        :new int[]{
            EGL14.EGL_NONE
        }
        ,0);
        if(encoderWindow==null||encoderWindow==EGL14.EGL_NO_SURFACE)throw new IllegalStateException("HLG encoder window EGL="+Integer.toHexString(EGL14.eglGetError()));
        }
        String vertex="#version 300 es\nin vec2 aPos;in vec2 aUv;uniform mat4 uMvp;uniform mat4 uTex;out vec2 uv;void main(){gl_Position=uMvp*vec4(aPos,0.0,1.0);uv=(uTex*vec4(aUv,0.0,1.0)).xy;}";
        String fragment=hdr?"#version 300 es\n#extension GL_EXT_YUV_target : require\nprecision highp float;uniform __samplerExternal2DY2YEXT camera;in vec2 uv;out vec4 color;void main(){vec3 yuv=texture(camera,uv).xyz-vec3(0.0625,0.5,0.5);vec3 rgb=mat3(1.1689,1.1689,1.1689,0.0,-0.1881,2.1502,1.6853,-0.6530,0.0)*yuv;color=vec4(clamp(rgb,0.0,1.0),1.0);}":"#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require\nprecision highp float;uniform samplerExternalOES camera;in vec2 uv;out vec4 color;void main(){color=texture(camera,uv);}";
        fragment=ExposureAssist.fragment(fragment);int v=shader(GLES30.GL_VERTEX_SHADER,vertex),f=shader(GLES30.GL_FRAGMENT_SHADER,fragment);
        program=GLES30.glCreateProgram();
        GLES30.glAttachShader(program,v);
        GLES30.glAttachShader(program,f);
        GLES30.glLinkProgram(program);
        int[] ok=new int[1];
        GLES30.glGetProgramiv(program,GLES30.GL_LINK_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(GLES30.glGetProgramInfoLog(program));
        GLES30.glDeleteShader(v);
        GLES30.glDeleteShader(f);
        vertices.put(new float[]{
            -1,-1,0,0,1,-1,1,0,-1,1,0,1,1,1,1,1
        }
        ).position(0);
        GLES30.glGenTextures(2,ids,0);
        for(int i=0;i<2;i++){
            final int index=i;
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,ids[i]);
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES30.GL_TEXTURE_MIN_FILTER,GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES30.GL_TEXTURE_MAG_FILTER,GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES30.GL_TEXTURE_WRAP_S,GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES30.GL_TEXTURE_WRAP_T,GLES30.GL_CLAMP_TO_EDGE);
            textures[i]=new SurfaceTexture(ids[i]);
            textures[i].setDefaultBufferSize(width,height);
            textures[i].setOnFrameAvailableListener(st->frame(index),gl);
            inputs[i]=new Surface(textures[i]);
        }
        int[] bits=new int[1];
        EGL14.eglGetConfigAttrib(display,config,EGL14.EGL_RED_SIZE,bits,0);
        diagnostics.put("rgbBits",bits[0]);int[] interval=new int[1];EGL14.eglGetConfigAttrib(display,config,EGL14.EGL_MIN_SWAP_INTERVAL,interval,0);diagnostics.put("minimumSwapInterval",interval[0]);diagnostics.put("requestedSwapInterval",0);
        diagnostics.put("hdr",hdr);
        diagnostics.put("renderer",GLES30.glGetString(GLES30.GL_RENDERER));
        diagnostics.put("changes",changes);
        diagnostics.put("colorPath",hdr?"10-bit YUV → highp BT2020 limited-range matrix → RGB10A2 HLG EGL surface → encoder":"SDR OES → encoder");
    }
    private void makeCurrent(EGLSurface surface){
        if(!EGL14.eglMakeCurrent(display,surface,surface,context))throw new IllegalStateException("EGL makeCurrent "+Integer.toHexString(EGL14.eglGetError()));
    }
    private int shader(int type,String source){
        int shader=GLES30.glCreateShader(type);
        GLES30.glShaderSource(shader,source);
        GLES30.glCompileShader(shader);
        int[] ok=new int[1];
        GLES30.glGetShaderiv(shader,GLES30.GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(GLES30.glGetShaderInfoLog(shader));
        return shader;
    }
    private static final class DrawBindings {
        final int program,nativeCopy,zebra,signal,tex,mvp,pos,uv,camera;
        DrawBindings(int p){program=p;nativeCopy=GLES30.glGetUniformLocation(p,"uNative");zebra=GLES30.glGetUniformLocation(p,"uZebraThreshold");signal=GLES30.glGetUniformLocation(p,"uSignalCoefficients");tex=GLES30.glGetUniformLocation(p,"uTex");mvp=GLES30.glGetUniformLocation(p,"uMvp");pos=GLES30.glGetAttribLocation(p,"aPos");uv=GLES30.glGetAttribLocation(p,"aUv");camera=GLES30.glGetUniformLocation(p,"camera");}
    }
    private boolean mirrorCapture(int index) {
        return index == 1 ? mirrorFront : mirrorRearCapture;
    }

    private void draw(EGLSurface window,int index,float rotation,boolean fit,long timestamp){
        makeCurrent(window);
        EGL14.eglSwapInterval(display,0);
        int[] dimension=new int[1];
        EGL14.eglQuerySurface(display,window,EGL14.EGL_WIDTH,dimension,0);
        int w=dimension[0];
        EGL14.eglQuerySurface(display,window,EGL14.EGL_HEIGHT,dimension,0);
        int h=dimension[0];
        GLES30.glViewport(0,0,w,h);
        GLES30.glClearColor(0,0,0,1);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        if(sourceBindings==null)sourceBindings=new DrawBindings(program);if(noiseFrameReady&&noiseBindings==null)noiseBindings=new DrawBindings(noiseCopyProgram);DrawBindings bindings=noiseFrameReady?noiseBindings:sourceBindings;GLES30.glUseProgram(bindings.program);
        GLES30.glUniform1f(bindings.nativeCopy,window==encoderWindow?1f:0f);
        Analysis monitor=analysis;int zebra=(window==previewWindow||window==rearWindow)&&monitor!=null?monitor.zebraPercent():0;
        GLES30.glUniform1f(bindings.zebra,ExposureAssist.thresholdForTarget(zebra,window==previewWindow||window==rearWindow));
        GLES30.glUniform3f(bindings.signal,hdr?.2627f:.2126f,hdr?.6780f:.7152f,hdr?.0593f:.0722f);
        android.opengl.Matrix.setIdentityM(mvp,0);
        if(fit){
            boolean fixed=window==previewWindow&&fixedPrimaryAngle>=0;if(fixed)rotation=fixedPrimaryAngle;
            float viewingAngle=window==rearWindow?previewRotation:fixed?fixedPrimaryAngle:previewMotion.value(SystemClock.uptimeMillis());
            boolean mirrored = window == rearWindow ? mirrorRear : mirrorCapture(index);
            if (window == previewWindow && index == 0 && mirrored) viewingAngle = previewRotation;
            float sourceAspect=(float)width/height;
            float effectiveAngle=index==1?(mirrored?rotation:2*viewingAngle-rotation):(mirrored?2*viewingAngle-rotation:rotation);
            float[] scale=RotationMotion.fit(effectiveAngle,sourceAspect,(float)w/h);
            if(window==rearWindow){float[] coverage=RearGeometry.coverage(sourceAspect,(float)w/h,(int)rotation,(int)viewingAngle,mirrorRear);android.opengl.Matrix.translateM(mvp,0,2*RearGeometry.horizontalShift(coverage[0]),0,0);}
            android.opengl.Matrix.scaleM(mvp,0,scale[0],scale[1],1);
            android.opengl.Matrix.rotateM(mvp,0,-rotation,0,0,1);
            if(mirrored){
                // Mirror in the viewer's horizontal axis, not a fixed panel axis.
                android.opengl.Matrix.rotateM(mvp,0,viewingAngle,0,0,1);
                android.opengl.Matrix.scaleM(mvp,0,-1,1,1);
                android.opengl.Matrix.rotateM(mvp,0,-viewingAngle,0,0,1);
            }
            // The front sensor faces the opposite way. Correct in the source
            // coordinate system before applying the viewer's mirror.
            if(index==1)android.opengl.Matrix.rotateM(mvp,0,fixed&&!mirrored?2*previewRotation:2*viewingAngle,0,0,1);
            android.opengl.Matrix.scaleM(mvp,0,sourceAspect,1,1);
        }else{
            android.opengl.Matrix.rotateM(mvp,0,-rotation,0,0,1);
            if (window == encoderWindow && mirrorCapture(index)) {
                boolean portrait = OrientationMath.portrait(previewRotation);
                android.opengl.Matrix.scaleM(mvp, 0, portrait ? 1 : -1, portrait ? -1 : 1, 1);
            }
            if(window!=analysisWindow&&index==1)android.opengl.Matrix.rotateM(mvp,0,2*previewRotation,0,0,1);
        }
        int bufferRotation=(int)Math.round(Math.toDegrees(Math.atan2(tex[1],tex[0]))/90)*90;
        android.opengl.Matrix.rotateM(mvp,0,bufferRotation+180,0,0,1);
        GLES30.glUniformMatrix4fv(bindings.tex,1,false,tex,0);
        GLES30.glUniformMatrix4fv(bindings.mvp,1,false,mvp,0);
        int p=bindings.pos,u=bindings.uv;
        vertices.position(0);
        GLES30.glVertexAttribPointer(p,2,GLES30.GL_FLOAT,false,16,vertices);
        vertices.position(2);
        GLES30.glVertexAttribPointer(u,2,GLES30.GL_FLOAT,false,16,vertices);
        GLES30.glEnableVertexAttribArray(p);
        GLES30.glEnableVertexAttribArray(u);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        if(noiseFrameReady)GLES30.glBindTexture(GLES30.GL_TEXTURE_2D,noise.texture());else GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,ids[index]);
        GLES30.glUniform1i(bindings.camera,0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP,0,4);
        int err=GLES30.glGetError();
        if(err!=GLES30.GL_NO_ERROR)throw new IllegalStateException("GL frame error "+err);
        if(window==analysisWindow)return;
        EGLExt.eglPresentationTimeANDROID(display,window,timestamp);
        if(!EGL14.eglSwapBuffers(display,window))throw new IllegalStateException("HLG buffer submit");
    }
    private void frame(int index){
        if(closed)return;
        try{
            long renderStart=System.nanoTime();
            long acquiredAt=System.nanoTime();textures[index].updateTexImage();stage(0,acquiredAt);
            sourceMeters[index].add(textures[index].getTimestamp());
            if(index!=active)return;
            textures[index].getTransformMatrix(tex);
            diagnostics.put("latestInputDataspace"+index,textures[index].getDataSpace());
            if(!diagnostics.has("inputMatrix"+index)){
                diagnostics.put("inputMatrix"+index,java.util.Arrays.toString(tex));
                diagnostics.put("inputDataspace"+index,textures[index].getDataSpace());
            }
            long timestamp=textures[index].getTimestamp();
            if(timestamp<=lastPts)return;
            if(timestampListener!=null)timestampListener.accept(timestamp);
            long noiseAt=System.nanoTime();boolean previousNoise=noiseFrameReady;noiseFrameReady=false;
            if(noiseRequested&&index==0){makeCurrent(temp);int nw=NoiseSampling.bufferWidth(width,height,tex),nh=NoiseSampling.bufferHeight(width,height,tex);if(noise==null||noiseWidth!=nw||noiseHeight!=nh){if(noise!=null)noise.release();noise=new TemporalNoiseReducer(nw,nh,hdr,true);noiseWidth=nw;noiseHeight=nh;}if(noiseCopyProgram==0)noiseCopyProgram=TemporalNoiseReducer.link("#version 300 es\nin vec2 aPos;in vec2 aUv;uniform mat4 uMvp;out vec2 uv;void main(){gl_Position=uMvp*vec4(aPos,0.,1.);uv=aUv;}",NoiseSampling.fragment());noise.render(ids[index],tex,timestamp,index);noiseFrameReady=true;}else if(previousNoise&&noise!=null)noise.reset();
            stage(1,noiseAt);if(enabled&&encoderWindow!=null){long encodeAt=System.nanoTime();draw(encoderWindow,index,0,false,timestamp);stage(2,encodeAt);}
            if(previewWindow!=null){if(primaryVisible){long primaryAt=System.nanoTime();draw(previewWindow,index,previewMotion.value(SystemClock.uptimeMillis()),true,timestamp);stage(3,primaryAt);primaryDraws++;}else primarySkipped++;}
            // The small monitor has its own presentation cadence. Do not feed
            // it 60 buffers/s and let its queue stall the recording surface.
            if(rearVisible&&rearWindow!=null&&(lastRearTimestamp==0||timestamp-lastRearTimestamp>=32000000L))try{long rearStart=System.nanoTime();draw(rearWindow,index,rearMotion.value(SystemClock.uptimeMillis()),true,timestamp);stage(4,rearStart);long rearCost=System.nanoTime()-rearStart;rearRenderNanos+=rearCost;rearMaxRenderNanos=Math.max(rearMaxRenderNanos,rearCost);rearDraws++;lastRearTimestamp=timestamp;}catch(Exception lost){boolean unexpected=rearVisible&&!closed;clearRear();if(unexpected){diagnostics.put("rearMonitorError",lost.toString());java.util.function.Consumer<String> listener=monitorFailure;if(listener!=null)listener.accept(lost.toString());}}
            if(requestedSwitch!=0&&enabled){
                JSONObject change=new JSONObject();
                change.put("source",index);
                change.put("switchWaitMs",(SystemClock.elapsedRealtimeNanos()-requestedSwitch)/1e6);
                change.put("gapUs",lastPts==0?0:(timestamp-lastPts)/1000);
                changes.put(change);
                requestedSwitch=0;
            }
            analyze(index,timestamp);
            lastPts=timestamp;
            if(!hdr||android.hardware.DataSpace.getTransfer(textures[index].getDataSpace())==android.hardware.DataSpace.TRANSFER_HLG){initialReadyFrames++;latestReadyTimestampNs=timestamp;}else initialReadyFrames=0;
            long cost=System.nanoTime()-renderStart;
            draws++;
            totalRenderNanos+=cost;
            maxRenderNanos=Math.max(maxRenderNanos,cost);
        }
        catch(Exception e){
            error=e.toString();
        }
    }
    private void destroyGl(){
        enabled=false;
        ResourceCleanup.run(()->makeCurrent(temp),()->{if(noise!=null)noise.release();},
            ()->{if(noiseCopyProgram!=0)GLES30.glDeleteProgram(noiseCopyProgram);},
            ()->{if(program!=0)GLES30.glDeleteProgram(program);},
            ()->{if(analysisFence!=0)GLES30.glDeleteSync(analysisFence);},
            ()->{if(analysisPbo!=0)GLES30.glDeleteBuffers(1,new int[]{analysisPbo},0);});
        for(int i=0;i<2;i++){
            final int index=i;
            ResourceCleanup.run(()->{if(inputs[index]!=null)inputs[index].release();},
                ()->{if(textures[index]!=null)textures[index].release();});
        }
        if(display!=null&&display!=EGL14.EGL_NO_DISPLAY){
            ResourceCleanup.run(()->EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT));
            for(EGLSurface window:new EGLSurface[]{previewWindow,rearWindow,encoderWindow,analysisWindow,temp})
                if(window!=null&&window!=EGL14.EGL_NO_SURFACE)ResourceCleanup.run(()->EGL14.eglDestroySurface(display,window));
            ResourceCleanup.run(()->{if(context!=null&&context!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(display,context);},
                ()->EGL14.eglTerminate(display),()->EGL14.eglReleaseThread());
        }
    }
    void release(){
        if(closed)return;
        closed=true;
        CountDownLatch done=new CountDownLatch(1);
        Runnable cleanup=()->{try{destroyGl();}finally{done.countDown();thread.quitSafely();}};
        if(Looper.myLooper()==gl.getLooper()){cleanup.run();return;}
        if(!gl.post(cleanup)){error="图像清理线程已退出";return;}
        try{if(!done.await(3,java.util.concurrent.TimeUnit.SECONDS))error="图像资源仍在后台释放";}
        catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
}
