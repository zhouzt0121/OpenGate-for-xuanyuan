package cn.opengatelab.camera;

import android.opengl.*;
import java.nio.*;
import org.json.*;

/** Small, bounded temporal correction. No spatial blur, exposure or saturation adjustment. */
final class TemporalNoiseReducer {
    private final int width,height,sourceTarget,program;
    private final int[] textures=new int[2],buffers=new int[2];
    private final FloatBuffer quad=ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private int output=-1,sourceIndex=-1;private long previousTime,frames,resets,totalNanos,maxNanos;
    private final float[] previousMatrix=new float[16];
    static final String VERTEX="#version 300 es\nin vec2 aPos;in vec2 aUv;uniform mat4 uTex;out vec2 cameraUv;out vec2 imageUv;void main(){gl_Position=vec4(aPos,0.,1.);cameraUv=(uTex*vec4(aUv,0.,1.)).xy;imageUv=aUv;}";
    static final String FILTER="\nvec3 readCurrent(vec2 p){SOURCE_READ}\nvoid main(){vec3 current=readCurrent(cameraUv);if(uHistory<.5){color=vec4(current,1.);return;}vec3 span=abs(dFdx(current))+abs(dFdy(current));vec3 lo=current-span,hi=current+span;vec3 old=texture(uPrevious,imageUv).rgb;vec3 delta=abs(current-old);float change=max(delta.r,max(delta.g,delta.b));float weight=.5*(1.-smoothstep(.004,.016,change));old=clamp(old,lo-vec3(2./1023.),hi+vec3(2./1023.));vec3 correction=clamp((old-current)*weight,vec3(-4./1023.),vec3(4./1023.));color=vec4(clamp(current+correction,0.,1.),1.);}";
    TemporalNoiseReducer(int w,int h,boolean hdr,boolean external){
        width=w;height=h;sourceTarget=external?GLES11Ext.GL_TEXTURE_EXTERNAL_OES:GLES30.GL_TEXTURE_2D;
        String header="#version 300 es\n"+(external?(hdr?"#extension GL_EXT_YUV_target : require\n":"#extension GL_OES_EGL_image_external_essl3 : require\n"):"")+"precision highp float;uniform highp "+(external?(hdr?"__samplerExternal2DY2YEXT":"samplerExternalOES"):"sampler2D")+" uCurrent;uniform highp sampler2D uPrevious;uniform float uHistory;uniform vec2 uPixel;uniform mat4 uTex;in vec2 cameraUv;in vec2 imageUv;out vec4 color;";
        String read=external&&hdr?"vec3 yuv=texture(uCurrent,p).xyz-vec3(.0625,.5,.5);return clamp(mat3(1.1689,1.1689,1.1689,0.,-.1881,2.1502,1.6853,-.6530,0.)*yuv,0.,1.);":"return texture(uCurrent,p).rgb;";
        program=link(VERTEX,header+FILTER.replace("SOURCE_READ",read));
        quad.put(new float[]{-1,-1,0,0,1,-1,1,0,-1,1,0,1,1,1,1,1}).position(0);
        GLES30.glGenTextures(2,textures,0);GLES30.glGenFramebuffers(2,buffers,0);
        try{for(int i=0;i<2;i++){
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D,textures[i]);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_MIN_FILTER,GLES30.GL_LINEAR);GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_MAG_FILTER,GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_WRAP_S,GLES30.GL_CLAMP_TO_EDGE);GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,GLES30.GL_TEXTURE_WRAP_T,GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D,0,GLES30.GL_RGB10_A2,w,h,0,GLES30.GL_RGBA,GLES30.GL_UNSIGNED_INT_2_10_10_10_REV,null);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER,buffers[i]);GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER,GLES30.GL_COLOR_ATTACHMENT0,GLES30.GL_TEXTURE_2D,textures[i],0);
            if(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)!=GLES30.GL_FRAMEBUFFER_COMPLETE)throw new IllegalStateException("10位降噪缓冲不可用");
        }}catch(RuntimeException error){release();throw error;}finally{GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER,0);}
        check("noise allocation");
    }
    void reset(){previousTime=0;sourceIndex=-1;resets++;}
    void render(int texture,float[] matrix,long timestamp,int source){
        long started=System.nanoTime();boolean valid=output>=0&&previousTime>0&&timestamp>previousTime&&timestamp-previousTime<=80000000L&&source==sourceIndex;
        if(valid)for(int i=0;i<16;i++)if(Math.abs(matrix[i]-previousMatrix[i])>.0001f){valid=false;break;}
        if(!valid)resets++;
        int target=output<0?0:1-output;
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER,buffers[target]);GLES30.glViewport(0,0,width,height);GLES30.glUseProgram(program);
        int pos=GLES30.glGetAttribLocation(program,"aPos"),uv=GLES30.glGetAttribLocation(program,"aUv");quad.position(0);GLES30.glVertexAttribPointer(pos,2,GLES30.GL_FLOAT,false,16,quad);quad.position(2);GLES30.glVertexAttribPointer(uv,2,GLES30.GL_FLOAT,false,16,quad);GLES30.glEnableVertexAttribArray(pos);GLES30.glEnableVertexAttribArray(uv);
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program,"uTex"),1,false,matrix,0);GLES30.glUniform2f(GLES30.glGetUniformLocation(program,"uPixel"),1f/width,1f/height);GLES30.glUniform1f(GLES30.glGetUniformLocation(program,"uHistory"),valid?1:0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);GLES30.glBindTexture(sourceTarget,texture);GLES30.glUniform1i(GLES30.glGetUniformLocation(program,"uCurrent"),0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);GLES30.glBindTexture(GLES30.GL_TEXTURE_2D,textures[output<0?1:output]);GLES30.glUniform1i(GLES30.glGetUniformLocation(program,"uPrevious"),1);GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP,0,4);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER,0);GLES30.glActiveTexture(GLES30.GL_TEXTURE0);check("noise draw");
        output=target;sourceIndex=source;previousTime=timestamp;System.arraycopy(matrix,0,previousMatrix,0,16);frames++;long cost=System.nanoTime()-started;totalNanos+=cost;maxNanos=Math.max(maxNanos,cost);
    }
    int texture(){return output<0?0:textures[output];}
    int framebuffer(){return output<0?0:buffers[output];}
    JSONObject report(){JSONObject j=new JSONObject();try{j.put("frames",frames);j.put("historyResets",resets);j.put("rgbBits",10);j.put("meanSubmitMs",frames==0?0:totalNanos/1e6/frames);j.put("maxSubmitMs",maxNanos/1e6);j.put("maximumCorrectionCode10",4);j.put("policy","motion-gated temporal only; derivative-neighborhood color clamp; two texture reads; reset on source/matrix/gap; no spatial blur, exposure, saturation or tone mapping");}catch(Exception ignored){}return j;}
    void release(){GLES30.glDeleteFramebuffers(2,buffers,0);GLES30.glDeleteTextures(2,textures,0);GLES30.glDeleteProgram(program);}
    static int link(String vertex,String fragment){int v=shader(GLES30.GL_VERTEX_SHADER,vertex),f=shader(GLES30.GL_FRAGMENT_SHADER,fragment),p=GLES30.glCreateProgram();GLES30.glAttachShader(p,v);GLES30.glAttachShader(p,f);GLES30.glLinkProgram(p);int[] ok=new int[1];GLES30.glGetProgramiv(p,GLES30.GL_LINK_STATUS,ok,0);GLES30.glDeleteShader(v);GLES30.glDeleteShader(f);if(ok[0]==0)throw new IllegalStateException(GLES30.glGetProgramInfoLog(p));return p;}
    private static int shader(int type,String source){int s=GLES30.glCreateShader(type);GLES30.glShaderSource(s,source);GLES30.glCompileShader(s);int[] ok=new int[1];GLES30.glGetShaderiv(s,GLES30.GL_COMPILE_STATUS,ok,0);if(ok[0]==0)throw new IllegalStateException(GLES30.glGetShaderInfoLog(s));return s;}
    static void check(String where){int error=GLES30.glGetError();if(error!=GLES30.GL_NO_ERROR)throw new IllegalStateException(where+" GL="+Integer.toHexString(error));}
}
