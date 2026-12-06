package cn.opengatelab.camera;

/** Signal-domain monitoring only: no scene-luminance or sensor clipping claim. */
final class ExposureAssist {
    static final class Histogram {
        final int[] bins;final int pixels;final boolean hlg;final double mean;
        Histogram(int[] values,int count,boolean hdr,double average){bins=values;pixels=count;hlg=hdr;mean=average;}
    }
    static Histogram histogram(byte[] rgba,boolean hlg){
        if(rgba==null||rgba.length==0||rgba.length%4!=0)throw new IllegalArgumentException("RGBA pixels required");
        int[] bins=new int[256];long sum=0;double r=hlg?.2627:.2126,g=hlg?.6780:.7152,b=hlg?.0593:.0722;
        for(int i=0;i<rgba.length;i+=4){int value=Math.max(0,Math.min(255,(int)Math.round(r*(rgba[i]&255)+g*(rgba[i+1]&255)+b*(rgba[i+2]&255))));bins[value]++;sum+=value;}
        int count=rgba.length/4;return new Histogram(bins,count,hlg,(double)sum/count/255);
    }
    static float thresholdForTarget(int percent,boolean monitor){return monitor&&percent>0?percent/100f:0f;}
    static final String ZEBRA_GLSL="uniform float uZebraThreshold;uniform vec3 uSignalCoefficients;vec3 exposureZebra(vec3 rgb){if(uZebraThreshold>0.0&&dot(rgb,uSignalCoefficients)+.000001>=uZebraThreshold){float stripe=step(.5,fract((gl_FragCoord.x+gl_FragCoord.y)/16.0));return mix(rgb,vec3(stripe),.65);}return rgb;}";
    static String fragment(String source){
        return source.replace("void main(){",ZEBRA_GLSL+"void main(){")
            .replace("color=vec4(clamp(rgb,0.0,1.0),1.0);","color=vec4(exposureZebra(clamp(rgb,0.0,1.0)),1.0);")
            .replace("color=texture(camera,uv);","color=vec4(exposureZebra(texture(camera,uv).rgb),1.0);");
    }
}
