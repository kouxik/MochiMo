package app.mochimo;

import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.FileOutputStream;
import org.junit.*;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.util.DataSource;
import java.time.Duration;
import android.os.Looper;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PlayerLayoutTest {
    static void layout(View v,int w,int h){
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.AT_MOST));
        v.layout(0,0,w,v.getMeasuredHeight());
    }
    static void draw(View v,String name)throws Exception{
        Bitmap bmp=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(bmp));
        try(FileOutputStream out=new FileOutputStream("build/"+name+".png")){
            bmp.compress(Bitmap.CompressFormat.PNG,100,out);
        }
    }
    @Test public void transportIsSeparate()throws Exception{
        Player p=new Player(RuntimeEnvironment.getApplication(),()->{});
        p.open(Uri.parse("content://clip/original"),Uri.parse("content://clip/result"),new Timeline(),true,0,false);
        for(int w:new int[]{288,328,608,800}){
            p.size(w,800);layout(p,w,1500);
            View video=p.getChildAt(1),scrub=p.getChildAt(2);
            LinearLayout keys=(LinearLayout)p.getChildAt(3);
            assertTrue(video.getBottom()<=scrub.getTop());
            assertTrue(scrub.getBottom()<=keys.getTop());
            int last=0;
            for(int i=0;i<5;i++){
                View key=keys.getChildAt(i);
                assertTrue(key.getWidth()>=48);
                assertTrue(key.getLeft()>=last);
                last=key.getRight();
            }
            assertTrue(last<=w);
            if(w==328)draw(p,"transport");
        }
    }
    @Test public void studio()throws Exception{
        RuntimeEnvironment.getApplication().getSharedPreferences("studio",0).edit().putBoolean("splash",false).commit();
        Main a=Robolectric.buildActivity(Main.class).setup().get();
        View v=a.findViewById(android.R.id.content);
        layout(v,360,800);layout(v,360,800);
        draw(v,"home");
    }
    @Test public void switchAndSeek()throws Exception{
        android.content.Context ctx=RuntimeEnvironment.getApplication();
        Uri src=Uri.parse("content://clip/before"),dst=Uri.parse("content://clip/after");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx,src),new ShadowMediaPlayer.MediaInfo(5000,1));
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx,dst),new ShadowMediaPlayer.MediaInfo(10000,1));
        Player p=new Player(ctx,()->{});
        p.size(328,800);layout(p,328,1200);
        TextureView texture=(TextureView)((FrameLayout)p.getChildAt(1)).getChildAt(0);
        texture.setSurfaceTexture(new SurfaceTexture(0));
        Timeline map=new Timeline();map.stretch=2;map.fps=60;
        p.open(src,dst,map,true,2000,false);
        Runnable wait=()->Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
        wait.run();
        LinearLayout keys=(LinearLayout)p.getChildAt(3);
        assertTrue(keys.getChildAt(3).isEnabled());
        assertEquals(1000,p.sourcePosition(),2);
        keys.getChildAt(3).performClick();wait.run();
        assertEquals(1009,p.sourcePosition(),2);
        keys.getChildAt(1).performClick();wait.run();
        assertEquals(1000,p.sourcePosition(),2);
        LinearLayout tabs=(LinearLayout)p.getChildAt(0);
        tabs.getChildAt(0).performClick();wait.run();
        assertTrue(tabs.getChildAt(0).isSelected());
        assertEquals(1000,p.sourcePosition(),2);
        keys.getChildAt(2).performClick();wait.run();
        assertTrue(p.sourcePosition()>1000);
        p.pause();p.release();
    }
    private TextView find(View v,String label){
        if(v instanceof TextView && ((TextView)v).getText().toString().equals(label))return (TextView)v;
        if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){
            TextView f=find(((ViewGroup)v).getChildAt(i),label);if(f!=null)return f;
        }
        return null;
    }
    private void tap(View root,String name){
        View v=find(root,name);assertNotNull(name,v);
        while(!v.isClickable())v=(View)v.getParent();v.performClick();
        layout(root,360,800);layout(root,360,800);
    }
    private Main screen(){
        RuntimeEnvironment.getApplication().getSharedPreferences("studio",0).edit().clear().putBoolean("splash",false).commit();
        return Robolectric.buildActivity(Main.class).setup().get();
    }
    @Test public void tabsAndModes()throws Exception{
        Main a=screen();View root=a.findViewById(android.R.id.content);
        layout(root,360,800);layout(root,360,800);
        tap(root,"Cleanup");assertNull(find(root,"Playback speed"));
        tap(root,"Extreme");assertTrue(find(root,"Extreme").isSelected());
        tap(root,"Optical flow");assertNull(find(root,"Detection sensitivity"));assertNotNull(find(root,"Playback speed"));
        tap(root,"Both");assertNotNull(find(root,"Detection sensitivity"));assertNotNull(find(root,"Playback speed"));
        tap(root,"Clips");draw(root,"clips");assertNotNull(find(root,"Open Studio"));
        tap(root,"Settings");draw(root,"settings");tap(root,"Matcha");assertEquals(1,a.theme);
        a.onBackPressed();layout(root,360,800);layout(root,360,800);
        assertNotNull(find(root,"Import video"));draw(root,"matcha");
        Intro intro=new Intro(a);intro.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));intro.layout(0,0,360,800);draw(intro,"welcome");
    }
    @Test public void saveIsExplicit()throws Exception{
        Main a=screen();View root=a.findViewById(android.R.id.content);
        layout(root,360,800);layout(root,360,800);
        Uri original=Uri.parse("content://example/clip.mp4");
        a.onActivityResult(9,-1,new android.content.Intent().setData(original));
        layout(root,360,800);layout(root,360,800);
        assertNotNull(find(root,"Render"));assertNull(find(root,"Save video"));
        java.io.File file=java.io.File.createTempFile("render-",".mp4",a.getCacheDir());
        byte[] movie={1,2,3,4};
        try(java.io.FileOutputStream f=new java.io.FileOutputStream(file)){f.write(movie);}
        org.robolectric.util.ReflectionHelpers.setField(a,"draft",file);
        org.robolectric.util.ReflectionHelpers.setField(a,"result",Uri.fromFile(file));
        org.robolectric.util.ReflectionHelpers.setField(a,"comparison",new Timeline());
        tap(root,"Settings");a.onBackPressed();layout(root,360,800);layout(root,360,800);
        assertNotNull(find(root,"Save video"));
        a.onBackPressed();android.app.AlertDialog alert=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(alert.isShowing());alert.dismiss();
        assertEquals(0,new Library(a).entries().length());
        java.io.ByteArrayOutputStream written=new java.io.ByteArrayOutputStream();
        Uri dest=Uri.parse("content://media/external/video/media/318");
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("media",new android.content.ContentProvider(){
            public boolean onCreate(){return true;}
            public String getType(Uri u){return "video/mp4";}
            public android.database.Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}
            public Uri insert(Uri u,android.content.ContentValues v){assertEquals(1,v.getAsInteger("is_pending").intValue());return dest;}
            public int update(Uri u,android.content.ContentValues v,String s,String[] a){assertEquals(0,v.getAsInteger("is_pending").intValue());return 1;}
            public int delete(Uri u,String s,String[] a){return 1;}
        });
        Shadows.shadowOf(a.getContentResolver()).registerOutputStream(dest,written);
        tap(root,"Save video");
        for(int i=0;i<100&&new Library(a).entries().length()==0;i++){Thread.sleep(10);Shadows.shadowOf(Looper.getMainLooper()).idle();}
        assertArrayEquals(movie,written.toByteArray());
        assertEquals(1,new Library(a).entries().length());
    }
    @Test public void backCollapsesBeforeClosing()throws Exception{
        Main a=screen();View root=a.findViewById(android.R.id.content);
        layout(root,360,800);layout(root,360,800);
        a.onActivityResult(9,-1,new android.content.Intent().setData(Uri.parse("content://test/orig")));
        layout(root,360,800);layout(root,360,800);
        Player p=org.robolectric.util.ReflectionHelpers.getField(a,"player");
        ((LinearLayout)p.getChildAt(3)).getChildAt(4).performClick();
        layout(root,800,360);layout(root,800,360);
        assertTrue("Expanded",p.isExpanded());
        assertTrue("Player "+p.getMeasuredWidth()+" x "+p.getMeasuredHeight()+" viewport "+p.getChildAt(1).getMeasuredHeight()+" target "+p.getChildAt(1).getLayoutParams().height+" root "+root.getHeight(),p.getMeasuredHeight()<=360);
        a.onBackPressed();assertFalse(p.isExpanded());assertNotNull(find(root,"Render"));
        a.onBackPressed();assertNotNull(find(root,"Import video"));
        tap(root,"Settings");a.onBackPressed();assertNotNull(find(root,"Import video"));
    }
    @Test public void splashAnimation()throws Exception{
        Main a=screen();
        Intro intro=new Intro(a);
        intro.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY));
        intro.layout(0,0,360,720);
        android.animation.ValueAnimator anim=org.robolectric.util.ReflectionHelpers.getField(intro,"clock");
        assertEquals(1360,anim.getDuration());
        if(Boolean.getBoolean("captureIntro")){
            FrameLayout host=new FrameLayout(a);host.setBackgroundColor(a.bg);host.addView(intro,-1,-1);
            host.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY));
            host.layout(0,0,360,720);
            for(int i=0;i<34;i++){
                anim.setCurrentPlayTime(i*40L);
                draw(host,String.format(java.util.Locale.US,"intro%02d",i));
            }
            intro.performClick();assertEquals(0,host.getChildCount());
        }
    }
    private void seed(Main a)throws Exception{
        org.json.JSONArray entries=new org.json.JSONArray();
        int n=0;
        for(String label:new String[]{"Optical flow  ·  240 fps","Cleanup","Both  ·  60 fps"}){
            entries.put(new org.json.JSONArray().put("content://media/external/video/media/"+(++n))
                .put(label).put(1798000500000L-n*200000).put(1200000*n));
        }
        a.getSharedPreferences("clips",0).edit().putString("saved",entries.toString()).commit();
    }
    @Test public void dayStudio()throws Exception{
        Main a=screen();View v=a.findViewById(android.R.id.content);
        layout(v,360,800);layout(v,360,800);
        tap(v,"Settings");tap(v,"Light");assertTrue(a.light);
        draw(v,"lightSettings");tap(v,"Studio");draw(v,"lightStudio");
        tap(v,"Anime presets");
        android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        tap(dialog.getWindow().getDecorView(),"Dialogue");
        assertFalse(find(v,"Optical flow")==null);
        assertNull(find(v,"Detection sensitivity"));assertTrue(find(v,"48").isSelected());
        assertEquals(1,a.pref.getInt("appearance",-1));
    }
    @Test public void clipActions()throws Exception{
        Main a=screen();seed(a);View v=a.findViewById(android.R.id.content);
        Library lib=new Library(a);Library.Clip one=lib.clips().get(0);
        assertEquals(3,lib.entries().length());lib.favorite(one.uri,true);
        android.util.LruCache<Uri,Bitmap> cache=org.robolectric.util.ReflectionHelpers.getField(a,"cache");
        Bitmap art=BitmapFactory.decodeResource(a.getResources(),R.drawable.sky);
        for(int i=0;i<3;i++)cache.put(lib.clips().get(i).uri,Bitmap.createBitmap(art,720-i*310,180,470,420));
        layout(v,360,800);layout(v,360,800);
        tap(v,"Clips");draw(v,"savedClips");
        tap(v,"Favorites");assertNull(find(v,"Cleanup"));tap(v,"All");
        tap(v,"Select");tap(v,"Cleanup");tap(v,"Both  ·  60 fps");
        assertNotNull(find(v,"2 selected"));draw(v,"selected");
        tap(v,"Delete");
        android.app.AlertDialog dlg=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        dlg.getButton(-2).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(3,lib.entries().length());
        a.onBackPressed();assertFalse(a.selecting);
        tap(v,"Settings");tap(v,"Light");tap(v,"Clips");draw(v,"lightClips");
        tap(v,"Select");tap(v,"Cleanup");tap(v,"Rename");
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        dlg=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        TextView field=(TextView)find(dlg.getWindow().getDecorView(),"Cleanup");
        assertTrue(field instanceof EditText);assertEquals(a.fg,field.getCurrentTextColor());
        field.setText("../bad");dlg.getButton(-1).performClick();
        assertTrue(dlg.isShowing());assertNotNull(field.getError());
        dlg.getButton(-2).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();tap(v,"Done");
        android.content.ContentValues[] last={null};
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("media",new android.content.ContentProvider(){
            public boolean onCreate(){return true;}
            public String getType(Uri u){return "video/mp4";}
            public android.database.Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}
            public Uri insert(Uri u,android.content.ContentValues v){return u;}
            public int update(Uri u,android.content.ContentValues v,String s,String[] a){last[0]=v;return 1;}
            public int delete(Uri u,String s,String[] a){return u.getLastPathSegment().equals("1")?0:1;}
        });
        assertFalse(lib.rename(one.uri,"../bad"));
        assertTrue(lib.rename(one.uri,"Moonlight.mp4"));
        assertEquals("Moonlight.mp4",last[0].getAsString("_display_name"));
        assertTrue(lib.clips().get(0).favorite);assertEquals("Moonlight",lib.clips().get(0).name);
        tap(v,"Select");tap(v,"Select all");tap(v,"Delete");
        dlg=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();dlg.getButton(-1).performClick();
        for(int i=0;i<100&&lib.entries().length()!=1;i++){Thread.sleep(10);Shadows.shadowOf(Looper.getMainLooper()).idle();}
        assertEquals(1,lib.entries().length());assertEquals(one.uri,lib.clips().get(0).uri);
    }
    @Test public void previousFpsAndRange()throws Exception{
        android.content.Context ctx=RuntimeEnvironment.getApplication();
        ctx.getSharedPreferences("studio",0).edit().clear().putBoolean("splash",false).putInt("fps",5).commit();
        Main a=Robolectric.buildActivity(Main.class).setup().get();
        View root=a.findViewById(android.R.id.content);
        layout(root,360,800);layout(root,360,800);assertTrue(find(root,"240").isSelected());
        Player p=new Player(ctx,()->{});
        Uri original=Uri.parse("content://test/range");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(ctx,original),new ShadowMediaPlayer.MediaInfo(5000,1));
        p.size(328,800);layout(p,328,1200);
        TextureView texture=(TextureView)((FrameLayout)p.getChildAt(1)).getChildAt(0);
        texture.setSurfaceTexture(new SurfaceTexture(0));
        p.open(original,null,null,false,800,false);
        Runnable wait=()->Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        wait.run();assertEquals(800,p.mark(),3);
        p.setRange(1200,2700);
        View play=((LinearLayout)p.getChildAt(3)).getChildAt(2);
        play.performClick();wait.run();assertTrue(p.sourcePosition()>=1200);
        p.pause();p.inspect(3200);wait.run();assertEquals(3200,p.mark(),3);
        play.performClick();wait.run();assertTrue(p.sourcePosition()<1500);
        p.release();
    }
}
