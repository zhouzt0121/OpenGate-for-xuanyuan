package cn.opengatelab.camera;

import android.app.*;import android.os.*;import android.opengl.*;import android.widget.TextView;
import java.nio.*;import java.io.*;import java.util.*;import org.json.*;

/** DUMP-only GPU image-quality checks. Never opens a camera or microphone. */
public class ExposureGpuProbeActivity extends Activity {
    private static final int W=1024,H=8,N=W*H;
    private int program,framebuffer,target;private int source;private long time=1000000000L;
    private final float[] matrix=new float[16];
    private final IntBuffer upload=ByteBuffer.allocateDirect(N*4).order(ByteOrder.nativeOrder()).asIntBuffer();
    private final IntBuffer download=ByteBuffer.allocateDirect(N*4).order(ByteOrder.nativeOrder()).asIntBuffer();
    public void onCreate(Bundle state){super.onCreate(state);TextView label=new TextView(this);label.setText("正在检查曝光辅助与成片隔离");setContentView(label);new Thread(this::test,"Exposure-GPU-QA").start();}
    private void test(){JSONObject report=new JSONObject();EGLDisplay display=EGL14.EGL_NO_DISPLAY;EGLContext context=EGL14.EGL_NO_CONTEXT;EGLSurface surface=EGL14.EGL_NO_SURFACE;
        try{
            display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);int[] v=new int[2];require(EGL14.eglInitialize(display,v,0,v,1),"EGL initialize");
            EGLConfig[] cfg=new EGLConfig[1];int[] count=new int[1];require(EGL14.eglChooseConfig(display,new int[]{EGL14.EGL_RENDERABLE_TYPE,EGLExt.EGL_OPENGL_ES3_BIT_KHR,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_NONE},0,cfg,0,1,count,0)&&count[0]>0,"EGL config");
            context=EGL14.eglCreateContext(display,cfg[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,3,EGL14.EGL_NONE},0);surface=EGL14.eglCreatePbufferSurface(display,cfg[0],new int[]{EGL14.EGL_WIDTH,W,EGL14.EGL_HEIGHT,H,EGL14.EGL_NONE},0);require(EGL14.eglMakeCurrent(display,surface,surface,context),"EGL current");
            report.put("renderer",GLES30.glGetString(GLES30.GL_RENDERER));report.put("version",GLES30.glGetString(GLES30.GL_VERSION));android.opengl.Matrix.setIdentityM(matrix,0);
            int[] ids=new int[1];GLES30.glGenTextures(1,ids,0);source=ids[0];GLES30.glBindTexture(GLES30.GL_TEXTURE_2D,source);GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_MIN_FILTER,GLES30.GL_NEAREST);GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_MAG_FILTER,GLES30.GL_NEAREST);GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_WRAP_S,GLES30.GL_CLAMP_TO_EDGE);GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_WRAP_T,GLES30.GL_CLAMP_TO_EDGE);GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D,0,GLES30.GL_RGB10_A2,W,H,0,GLES30.GL_RGBA,GLES30.GL_UNSIGNED_INT_2_10_10_10_REV,null);
            GLES30.glGenTextures(1,ids,0);target=ids[0];GLES30.glBindTexture(GLES30.GL_TEXTURE_2D,target);GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_MIN_FILTER,GLES30.GL_NEAREST);GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_MAG_FILTER,GLES30.GL_NEAREST);GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D,0,GLES30.GL_RGB10_A2,W,H,0,GLES30.GL_RGBA,GLES30.GL_UNSIGNED_INT_2_10_10_10_REV,null);
            GLES30.glGenFramebuffers(1,ids,0);framebuffer=ids[0];GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER,framebuffer);GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER,GLES30.GL_COLOR_ATTACHMENT0,GLES30.GL_TEXTURE_2D,target,0);require(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)==GLES30.GL_FRAMEBUFFER_COMPLETE,"FBO");
            program=TemporalNoiseReducer.link("#version 300 es\nin vec2 aPos;in vec2 aUv;out vec2 uv;void main(){gl_Position=vec4(aPos,0.,1.);uv=aUv;}",ExposureAssist.fragment("#version 300 es\nprecision highp float;uniform highp sampler2D camera;in vec2 uv;out vec4 color;void main(){color=texture(camera,uv);}"));
            int[] pixels=new int[N];for(int i=0;i<N;i++){int x=i%W;pixels[i]=pack(x,x,x);}
            int exact=0,changed=0;for(boolean hlg:new boolean[]{false,true})for(int threshold:new int[]{0,75,90,95,100}){
                report.put("testingHlg",hlg);report.put("testingThreshold",threshold);int[] encoded=render(pixels,ExposureAssist.thresholdForTarget(threshold,false),hlg);require(maxError(pixels,encoded)==0,"recorded pixels must remain exact");exact++;
                int[] monitor=render(pixels,ExposureAssist.thresholdForTarget(threshold,true),hlg);
                for(int i=0;i<N;i++){int x=i%W;if(threshold==0||x/1023.0<threshold/100.0-.001)require(maxError(new int[]{pixels[i]},new int[]{monitor[i]})==0,"zebra below threshold");if(pixels[i]!=monitor[i])changed++;}
                if(threshold>0)require(maxError(pixels,monitor)>10,"zebra must be visible");
            }
            report.put("recordingIsolationCases",exact);report.put("disabledMaxErrorCode10",0);report.put("belowThresholdMaxErrorCode10",0);report.put("changedMonitorPixels",changed);report.put("signalCoefficients","BT709 / BT2020 HLG encoded-domain");report.put("passed",true);

        }catch(Throwable error){try{report.put("passed",false);report.put("error",error.toString());}catch(Exception ignored){}}
        finally{try{if(program!=0)GLES30.glDeleteProgram(program);if(framebuffer!=0)GLES30.glDeleteFramebuffers(1,new int[]{framebuffer},0);if(target!=0)GLES30.glDeleteTextures(1,new int[]{target},0);if(source!=0)GLES30.glDeleteTextures(1,new int[]{source},0);}catch(Exception ignored){}if(display!=EGL14.EGL_NO_DISPLAY){EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);if(surface!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(display,surface);if(context!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(display,context);EGL14.eglTerminate(display);}}
        try(FileOutputStream file=new FileOutputStream(new File(getExternalFilesDir(null),"exposure-gpu-report.json"))){file.write(report.toString(2).getBytes("UTF-8"));}catch(Exception ignored){}runOnUiThread(()->finish());
    }
    private int[] render(int[] pixels,float threshold,boolean hlg){
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER,framebuffer);GLES30.glViewport(0,0,W,H);GLES30.glUseProgram(program);
        FloatBuffer quad=ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();quad.put(new float[]{-1,-1,0,0,1,-1,1,0,-1,1,0,1,1,1,1,1}).position(0);
        int pos=GLES30.glGetAttribLocation(program,"aPos"),uv=GLES30.glGetAttribLocation(program,"aUv");quad.position(0);GLES30.glVertexAttribPointer(pos,2,GLES30.GL_FLOAT,false,16,quad);quad.position(2);GLES30.glVertexAttribPointer(uv,2,GLES30.GL_FLOAT,false,16,quad);GLES30.glEnableVertexAttribArray(pos);GLES30.glEnableVertexAttribArray(uv);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);GLES30.glBindTexture(GLES30.GL_TEXTURE_2D,source);upload.clear();upload.put(pixels).position(0);GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D,0,0,0,W,H,GLES30.GL_RGBA,GLES30.GL_UNSIGNED_INT_2_10_10_10_REV,upload);GLES30.glUniform1i(GLES30.glGetUniformLocation(program,"camera"),0);
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program,"uZebraThreshold"),threshold);GLES30.glUniform3f(GLES30.glGetUniformLocation(program,"uSignalCoefficients"),hlg?.2627f:.2126f,hlg?.6780f:.7152f,hlg?.0593f:.0722f);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP,0,4);download.clear();GLES30.glReadPixels(0,0,W,H,GLES30.GL_RGBA,GLES30.GL_UNSIGNED_INT_2_10_10_10_REV,download);TemporalNoiseReducer.check("zebra read");int[] result=new int[N];download.position(0);download.get(result);return result;
    }
    private static int pack(int r,int g,int b){return r|(g<<10)|(b<<20)|(3<<30);}
    private static int maxError(int[] a,int[] b){int max=0;for(int i=0;i<a.length;i++)for(int k=0;k<3;k++)max=Math.max(max,Math.abs(((a[i]>>>(k*10))&1023)-((b[i]>>>(k*10))&1023)));return max;}
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
}
