package cn.opengatelab.camera;

/** Keep the intermediate sample grid in the camera texture's transformed axes. */
final class NoiseSampling {
    static boolean swapsAxes(float[] matrix){
        if(matrix==null||matrix.length!=16)throw new IllegalArgumentException("Texture matrix required");
        return Math.abs(matrix[1])+Math.abs(matrix[4])>Math.abs(matrix[0])+Math.abs(matrix[5]);
    }
    static int bufferWidth(int width,int height,float[] matrix){return swapsAxes(matrix)?height:width;}
    static int bufferHeight(int width,int height,float[] matrix){return swapsAxes(matrix)?width:height;}
    static String fragment(){
        return "#version 300 es\nprecision highp float;uniform highp sampler2D camera;uniform float uNative;in vec2 uv;out vec4 color;"
            +ExposureAssist.ZEBRA_GLSL
            +"void main(){ivec2 size=textureSize(camera,0);vec4 value=uNative>.5?texelFetch(camera,clamp(ivec2(uv*vec2(size)),ivec2(0),size-1),0):texture(camera,uv);color=vec4(exposureZebra(value.rgb),1.0);}";
    }
}
