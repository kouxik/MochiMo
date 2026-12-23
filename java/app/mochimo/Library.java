package app.mochimo;
import android.content.*;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.*;
import org.json.*;

// Only the explicit Save action publishes to the Android video collection.
final class Library {
    private final Context ctx;
    private final SharedPreferences prefs;
    Library(Context c){ctx=c.getApplicationContext();prefs=ctx.getSharedPreferences("clips",0);}
    JSONArray entries(){
        try{return new JSONArray(prefs.getString("saved","[]"));}catch(JSONException e){return new JSONArray();}
    }
    Uri save(File draft,String label)throws IOException{
        if(!draft.isFile()||draft.length()==0)throw new IOException("Render unavailable. Render again to save.");
        ContentResolver resolver=ctx.getContentResolver();
        ContentValues values=new ContentValues();
        long now=System.currentTimeMillis();
        values.put("_display_name","MochiMo_"+now+".mp4");
        values.put("mime_type","video/mp4");
        values.put("relative_path","Movies/MochiMo");
        values.put("is_pending",1);
        Uri out=resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values);
        if(out==null)throw new IOException("Unable to create video");
        boolean done=false;
        try{
            try(InputStream src=new FileInputStream(draft);OutputStream dest=resolver.openOutputStream(out)){
                if(dest==null)throw new IOException("Unable to write video");
                byte[] buf=new byte[256*1024];int read;
                while((read=src.read(buf))!=-1)dest.write(buf,0,read);
            }
            values.clear();values.put("is_pending",0);
            if(resolver.update(out,values,null,null)==0)throw new IOException("Could not publish the video");
            done=true;
            add(out,label,now,draft.length());
            return out;
        }finally{if(!done)resolver.delete(out,null,null);}
    }
    // v0.3 stored four fields. Optional slots 4 and 5 hold a custom title and a star.
    static final class Clip {
        final Uri uri;
        final String name,mode;
        final long date,size;
        final boolean favorite;
        Clip(JSONArray a){
            uri=Uri.parse(a.optString(0));mode=a.optString(1);date=a.optLong(2);size=a.optLong(3);
            name=a.optString(4,"").isEmpty()?mode:a.optString(4);favorite=a.optBoolean(5);
        }
    }
    java.util.List<Clip> clips(){
        JSONArray all=entries();
        java.util.List<Clip> items=new java.util.ArrayList<>();
        for(int i=0;i<all.length();i++){
            JSONArray a=all.optJSONArray(i);
            if(a!=null&&a.length()>=4)items.add(new Clip(a));
        }
        return items;
    }
    private synchronized void modify(Uri uri,int field,Object value){
        JSONArray all=entries();
        for(int i=0;i<all.length();i++){
            JSONArray a=all.optJSONArray(i);
            if(a==null||!uri.toString().equals(a.optString(0)))continue;
            if(field<0)all.remove(i);
            else try{
                if(a.length()<5)a.put("");
                a.put(field,value);
            }catch(JSONException e){throw new IllegalStateException(e);}
            prefs.edit().putString("saved",all.toString()).apply();return;
        }
    }
    void favorite(Uri uri,boolean value){modify(uri,5,value);}
    static String cleanName(String text){
        String name=text.trim().replaceFirst("(?i)[.]mp4$","").trim();
        if(name.length()>64||name.isEmpty()||name.startsWith(".")||name.endsWith("."))return "";
        for(char ch:name.toCharArray())if(Character.isISOControl(ch)||"/\\:*?\"<>|".indexOf(ch)>=0)return "";
        return name;
    }
    boolean rename(Uri uri,String raw){
        String name=cleanName(raw);
        if(name.isEmpty())return false;
        ContentValues change=new ContentValues();change.put(MediaStore.MediaColumns.DISPLAY_NAME,name+".mp4");
        try{
            if(ctx.getContentResolver().update(uri,change,null,null)!=1)return false;
            modify(uri,4,name);return true;
        }catch(RuntimeException unavailable){return false;}
    }
    boolean delete(Uri uri){
        try{
            if(ctx.getContentResolver().delete(uri,null,null)!=1){
                // A file removed in Gallery may already be absent.
                try(android.database.Cursor c=ctx.getContentResolver().query(uri,new String[]{"_id"},null,null,null)){
                    if(c==null||c.moveToFirst())return false;
                }
            }
            modify(uri,-1,null);return true;
        }catch(RuntimeException unavailable){return false;}
    }
    private synchronized void add(Uri out,String label,long now,long bytes){
        JSONArray old=entries(),all=new JSONArray();
        all.put(new JSONArray().put(out.toString()).put(label).put(now).put(bytes));
        for(int i=0;i<old.length();i++)all.put(old.opt(i));
        prefs.edit().putString("saved",all.toString()).apply();
    }
}
