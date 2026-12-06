package cn.opengatelab.camera;

import android.content.Context;
import android.util.AtomicFile;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** One bounded, app-private report; never a public recording sidecar. */
final class RecordingReportWriter {
    static void write(Context context,JSONObject report)throws IOException{
        File folder=context.getExternalFilesDir(null);
        if(folder==null)throw new IOException("诊断目录不可用");
        AtomicFile file=new AtomicFile(new File(folder,"last-recording-report.json"));
        FileOutputStream output=null;
        try{
            output=file.startWrite();output.write(report.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        }catch(Exception error){
            if(output!=null)file.failWrite(output);
            throw new IOException("诊断报告保存失败",error);
        }
    }
}
