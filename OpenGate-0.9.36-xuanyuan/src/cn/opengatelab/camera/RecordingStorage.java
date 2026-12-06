package cn.opengatelab.camera;

import android.content.*;
import android.database.Cursor;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import java.io.IOException;
import java.util.Map;

/** Journal only files created by this app. Nonempty failed captures are never deleted. */
final class RecordingStorage {
    private static android.content.SharedPreferences journal(Context c){return c.getSharedPreferences("pending-captures",Context.MODE_PRIVATE);}
    static void remember(Context c,Uri uri,String name)throws IOException{
        if(!journal(c).edit().putString(uri.toString(),name).commit())throw new IOException("无法记录待保存文件");
    }
    static void publish(Context c,Uri uri)throws IOException{
        ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.IS_PENDING,0);
        if(c.getContentResolver().update(uri,values,null,null)!=1)throw new IOException("文件发布失败，保留待恢复记录");
        journal(c).edit().remove(uri.toString()).commit();
    }
    private static boolean playableVideo(Context c,Uri uri){
        MediaExtractor reader=new MediaExtractor();
        try{reader.setDataSource(c,uri,null);for(int i=0;i<reader.getTrackCount();i++){
            MediaFormat format=reader.getTrackFormat(i);
            if(format.getString(MediaFormat.KEY_MIME).startsWith("video/")){
                reader.selectTrack(i);return reader.getSampleTime()>=0&&reader.getSampleSize()>0;
            }
        }}catch(Exception ignored){}finally{reader.release();}return false;
    }
    private static boolean readableWave(Context c,Uri uri,long bytes){
        try(java.io.InputStream input=c.getContentResolver().openInputStream(uri)){
            byte[] header=new byte[44];int count=0,n;while(count<44&&(n=input.read(header,count,44-count))>0)count+=n;
            java.nio.ByteBuffer b=java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            return count==44&&header[0]=='R'&&header[1]=='I'&&header[2]=='F'&&header[3]=='F'&&header[8]=='W'&&header[9]=='A'&&header[10]=='V'&&header[11]=='E'&&bytes>44&&Integer.toUnsignedLong(b.getInt(40))==bytes-44;
        }catch(Exception ignored){return false;}
    }
    static String recover(Context c,Uri uri,String name){
        if(uri==null)return "";
        try{
            try(Cursor row=c.getContentResolver().query(uri,new String[]{MediaStore.MediaColumns.IS_PENDING},null,null,null)){
                if(row==null)throw new IOException("无法查询待保存文件");
                if(!row.moveToFirst()){journal(c).edit().remove(uri.toString()).commit();return "";}
                if(row.getInt(0)==0){journal(c).edit().remove(uri.toString()).commit();return "已保存 "+name;}
            }
            long bytes;
            try(ParcelFileDescriptor fd=c.getContentResolver().openFileDescriptor(uri,"r")){if(fd==null)throw new IOException("文件不可读取");bytes=fd.getStatSize();}
            if(bytes==0){if(c.getContentResolver().delete(uri,null,null)!=1)throw new IOException("无法移除空文件");journal(c).edit().remove(uri.toString()).commit();return "已清理空文件 "+name;}
            if(bytes<0)throw new IOException("无法确认文件大小");
            boolean playable=name.endsWith(".mp4")?playableVideo(c,uri):name.endsWith(".wav")&&readableWave(c,uri,bytes);
            if(!playable){
                ContentValues label=new ContentValues();int dot=name.lastIndexOf('.');
                label.put(MediaStore.MediaColumns.DISPLAY_NAME,dot<0?name+"_未完成":name.substring(0,dot)+"_未完成"+name.substring(dot));
                if(c.getContentResolver().update(uri,label,null,null)!=1)throw new IOException("无法标记未完成文件");
            }
            publish(c,uri);
            return playable?"已保住可读取的文件 "+name:"已保留未完成文件（可能无法播放） "+name;
        }catch(Exception error){Diagnostics.event(c,"SAVE recovery pending "+name+" "+error);return "文件已保留，稍后重试恢复："+name;}
    }
    static String recoverOutstanding(Context c){
        StringBuilder result=new StringBuilder();
        for(Map.Entry<String,?> entry:journal(c).getAll().entrySet()){
            if(!entry.getKey().startsWith("content://media/")||!(entry.getValue() instanceof String))continue;
            String status=recover(c,Uri.parse(entry.getKey()),(String)entry.getValue());
            if(!status.isEmpty()){if(result.length()>0)result.append('\n');result.append(status);}
        }
        return result.toString();
    }
}
