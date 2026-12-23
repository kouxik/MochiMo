package app.mochimo;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.MediaFormat;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.Locale;

// All views, including transport controls, belong to the activity. No popup windows.
final class Player extends LinearLayout implements TextureView.SurfaceTextureListener {
    private int textColor=0xfff3edff, ink=0xff13121d, lilac=0xff8d7dfb, muted=0xfff9b4c6;
    private final TextureView texture;
    private final FrameLayout viewport;
    private final TextView before,after,time,length,message;
    private final LinearLayout tabs;
    private final SeekBar seek;
    private final Key play,mute,previous,next,expand;
    private boolean ready,playing,dragging,resume,mutedSound,output,suspended,expanded,seeking;
    private int duration,position,sourceFps=30;
    private int loopIn,loopOut;
    void setRange(int first,int last){loopIn=first;loopOut=last;}
    int mark(){
        if(output||!ready)return -1;
        pause();return position;
    }
    int endTime(){return ready&&!output?duration:0;}
    private boolean outside(){return !output&&(position<loopIn||(loopOut!=0&&position>=loopOut));}
    private MediaPlayer media;
    private Timeline timeline;
    private Uri source,result;
    private final Runnable resize;
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable box(int c,int r){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));return d;}
    private TextView label(String text,int sp){
        TextView v=new TextView(getContext());v.setText(text);v.setTextSize(sp);v.setTextColor(muted);
        v.setGravity(Gravity.CENTER);v.setTypeface(Typeface.DEFAULT_BOLD);return v;
    }
    private LinearLayout row(){LinearLayout r=new LinearLayout(getContext());r.setGravity(Gravity.CENTER);r.setOrientation(HORIZONTAL);return r;}
    private void weighted(LinearLayout r,View v,int h){r.addView(v,new LayoutParams(0,dp(h),1));}
    // Draw in a fixed viewBox. Icons cannot spill into the video or neighboring keys.
    private final class Key extends View{
        final int index;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        Key(int i,String name,Runnable click){
            super(Player.this.getContext());index=i;setContentDescription(name);
            setOnClickListener(v->click.run());setFocusable(true);
            p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeWidth(2);
        }
        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
        @Override protected void onDraw(Canvas c){
            float scale=Math.min(getWidth(),getHeight())/48f;
            c.translate(getWidth()/2f,getHeight()/2f);c.scale(scale,scale);
            p.setStyle(Paint.Style.FILL);
            if(index==2||isPressed()||isFocused()){
                p.setColor(isPressed()?0xffffb4d9:index==2?lilac:0x668d7dfb);c.drawCircle(0,0,21,p);
            }
            p.setColor(index==2?ink:textColor);path.reset();
            if(index==2){
                if(playing){c.drawRect(-7,-8,-2,8,p);c.drawRect(2,-8,7,8,p);}
                else{path.moveTo(-5,-9);path.lineTo(9,0);path.lineTo(-5,9);path.close();c.drawPath(path,p);}
            }else if(index==0){
                path.moveTo(-10,-4);path.lineTo(-6,-4);path.lineTo(0,-9);path.lineTo(0,9);path.lineTo(-6,4);path.lineTo(-10,4);path.close();c.drawPath(path,p);
                p.setStyle(Paint.Style.STROKE);
                if(mutedSound){c.drawLine(4,-3,10,3,p);c.drawLine(4,3,10,-3,p);}
                else{c.drawArc(-6,-10,10,10,-47,94,false,p);c.drawArc(-3,-5,5,5,-45,90,false,p);}
            }else if(index==4){
                for(int i=0;i<4;i++){
                    float a=expanded?4:10,b=expanded?10:4;
                    c.drawLine(a,a,a,b,p);c.drawLine(a,a,b,a,p);c.rotate(90);
                }
            }else{
                if(index==1)c.scale(-1,1);
                c.drawLine(-5,-8,3,0,p);c.drawLine(3,0,-5,8,p);c.drawLine(8,-8,8,8,p);
            }
        }
    }
    Player(Context context,Runnable resize){
        super(context);this.resize=resize;setOrientation(VERTICAL);
        Style style=context instanceof Style?(Style)context:null;
        if(style!=null){lilac=style.accent;muted=style.muted;textColor=style.fg;}
        setBackground(box(style==null?0xff291b36:style.card,20));
        tabs=row();tabs.setPadding(dp(5),dp(5),dp(5),dp(5));
        before=label("Before",14);after=label("After",14);
        weighted(tabs,before,44);weighted(tabs,after,44);addView(tabs,-1,-2);
        before.setOnClickListener(v->select(false));after.setOnClickListener(v->select(true));
        viewport=new FrameLayout(context);viewport.setBackground(box(Color.BLACK,16));viewport.setClipToOutline(true);
        texture=new TextureView(context);texture.setOpaque(false);texture.setSurfaceTextureListener(this);
        viewport.addView(texture,-1,-1);
        message=label("",14);message.setTextColor(Color.WHITE);
        viewport.addView(message,-1,-1);viewport.setOnClickListener(v->toggle());
        addView(viewport,-1,dp(200));
        LinearLayout scrub=row();scrub.setPadding(dp(12),0,dp(12),0);
        time=label("0:00",12);length=label("0:00",12);
        scrub.addView(time);seek=new SeekBar(context);seek.setContentDescription("Video position");
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(lilac));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(style==null?0xfff77a9b:style.rose));
        weighted(scrub,seek,42);scrub.addView(length);addView(scrub,-1,-2);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){s.getParent().requestDisallowInterceptTouchEvent(true);boolean wasPlaying=playing;dragging=true;pause();resume=wasPlaying;}
            public void onProgressChanged(SeekBar s,int pos,boolean user){
                if(user){time.setText(clock(pos));if(!dragging)jump(pos);}
            }
            public void onStopTrackingTouch(SeekBar s){s.getParent().requestDisallowInterceptTouchEvent(false);dragging=false;jump(s.getProgress());if(resume)start();}
        });
        LinearLayout keys=row();keys.setPadding(dp(4),0,dp(4),dp(6));
        mute=new Key(0,"Mute",()->{mutedSound=!mutedSound;volume();});
        previous=new Key(1,"Previous frame",()->step(-1));
        play=new Key(2,"Play",this::toggle);
        next=new Key(3,"Next frame",()->step(1));
        expand=new Key(4,"Expand",()->{expanded=!expanded;resize.run();update();});
        for(Key key:new Key[]{mute,previous,play,next,expand})weighted(keys,key,48);
        addView(keys,-1,-2);update();
    }
    boolean showingResult(){return output;}
    int playbackPosition(){remember();return position;}
    boolean isExpanded(){return expanded;}
    void collapse(){if(expanded){expanded=false;resize.run();update();}}
    void size(int w,int h){
        int overhead=dp(result!=null?164:110);
        int height=expanded?Math.max(dp(100),h-overhead):Math.max(dp(164),Math.min(dp(350),w*9/16));
        if(viewport.getLayoutParams().height!=height){viewport.getLayoutParams().height=height;viewport.requestLayout();}
    }
    void open(Uri original,Uri rendered,Timeline map,boolean show,int ms,boolean auto){
        release();source=original;result=rendered;timeline=map;output=show&&rendered!=null;
        position=ms;playing=auto;suspended=false;
        sourceFps=map!=null?map.sourceFps:30;
        tabs.setVisibility(rendered==null?GONE:VISIBLE);
        for(TextView tab:new TextView[]{before,after}){
            boolean selected=output==(tab==after);
            tab.setSelected(selected);tab.setBackground(box(selected?lilac:0,13));tab.setTextColor(selected?ink:muted);
        }
        setVisibility(VISIBLE);resize.run();prepare();
    }
    private void select(boolean after){
        if(output==after||suspended||result==null)return;
        remember();
        open(source,result,timeline,after,timeline.convert(position,after),playing);
    }
    int sourcePosition(){
        remember();int ms=output?timeline.convert(position,false):position;
        return Math.max(0,ms);
    }
    void inspect(int ms){
        if(output)open(source,result,timeline,false,ms,false);
        else {pause();jump(ms);}
    }
    void suspend(){
        pause();release();suspended=true;message.setText("Processing video…");update();
    }
    private void prepare(){
        if(source==null||media!=null||suspended)return;
        message.setVisibility(VISIBLE);message.setBackgroundColor(Color.BLACK);message.setText("Loading…");
        update();if(!texture.isAvailable())return;
        MediaPlayer mp=new MediaPlayer();media=mp;
        try{
            Surface surface=new Surface(texture.getSurfaceTexture());
            try{mp.setSurface(surface);}finally{surface.release();}
            mp.setDataSource(getContext(),output?result:source);
            mp.setOnErrorListener((p,w,e)->{if(p==media)failure();return true;});
            mp.setOnVideoSizeChangedListener((p,w,h)->{if(p==media)fit();});
            mp.setOnInfoListener((p,what,extra)->{
                if(p==media&&what==MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)message.setVisibility(GONE);
                return false;
            });
            mp.setOnSeekCompleteListener(p->{
                if(p!=media)return;
                seeking=false;message.setVisibility(GONE);sync();
            });
            mp.setOnPreparedListener(p->{
                if(p!=media)return;
                ready=true;duration=Math.max(1,p.getDuration());seek.setMax(duration);length.setText(clock(duration));
                if(!output)try{
                    for(MediaPlayer.TrackInfo track:p.getTrackInfo()){
                        if(track.getTrackType()==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO){
                            MediaFormat f=track.getFormat();
                            if(f!=null)try{sourceFps=Math.max(1,f.getInteger(MediaFormat.KEY_FRAME_RATE,sourceFps));}
                            catch(ClassCastException ex){sourceFps=Math.max(1,Math.round(f.getFloat(MediaFormat.KEY_FRAME_RATE)));}
                        }
                    }
                }catch(RuntimeException ignored){}
                p.setLooping(true);volume();fit();jump(position);if(playing)start();update();
            });
            mp.prepareAsync();
        }catch(Exception e){failure();}
    }
    private void fit(){
        if(media==null||!ready)return;
        int w=texture.getWidth(),h=texture.getHeight(),vw=media.getVideoWidth(),vh=media.getVideoHeight();
        if(Math.min(Math.min(w,h),Math.min(vw,vh))<=0)return;
        float s=Math.min((float)w/vw,(float)h/vh);
        Matrix m=new Matrix();m.setScale(vw*s/w,vh*s/h,w/2f,h/2f);texture.setTransform(m);
    }
    private void failure(){
        release();playing=false;message.setVisibility(VISIBLE);message.setText("Playback unavailable  ·  Tap to retry");update();
    }
    private void remember(){if(ready&&!seeking&&!dragging)position=Math.max(0,media.getCurrentPosition());}
    static String clock(int ms){return String.format(Locale.US,"%d:%02d.%02d",ms/60000,(ms/1000)%60,(ms%1000)/10);}
    private void sync(){if(!dragging){seek.setProgress(position);time.setText(clock(position));}}
    private final Runnable tick=new Runnable(){
        public void run(){if(playing&&ready){
            remember();
            if(!seeking&&!dragging&&outside())jump(loopIn);
            sync();postDelayed(this,!output&&loopOut>0?24:80);
        }}
    };
    private void volume(){
        if(ready){float v=mutedSound?0:1;media.setVolume(v,v);}
        mute.setContentDescription(mutedSound?"Unmute":"Mute");mute.invalidate();
    }
    private void update(){
        for(View v:new View[]{play,seek,previous,next,mute}){v.setEnabled(ready);v.setAlpha(ready?1f:0.4f);}
        play.setContentDescription(playing?"Pause":"Play");play.invalidate();
        expand.setContentDescription(expanded?"Collapse":"Expand");expand.invalidate();
        setKeepScreenOn(playing&&ready);
    }
    private void step(int direction){
        if(!ready)return;
        pause();int fps=output?timeline.fps:sourceFps;
        jump(position+direction*Math.max(1,Math.round(1000f/fps)));
    }
    private void jump(int ms){
        position=Math.max(0,ms);
        if(!ready)return;
        position=Math.min(position,duration-1);seeking=true;
        media.seekTo(position,MediaPlayer.SEEK_CLOSEST);sync();
    }
    private void toggle(){if(ready){if(playing)pause();else start();}else if(!suspended)prepare();}
    private void start(){
        if(!ready)return;
        if(outside())jump(loopIn);
        playing=true;media.start();removeCallbacks(tick);post(tick);update();
    }
    void pause(){
        resume=false;
        if(ready&&playing){media.pause();remember();}
        playing=false;removeCallbacks(tick);update();
    }
    void release(){
        removeCallbacks(tick);ready=false;seeking=false;dragging=false;
        MediaPlayer old=media;media=null;if(old!=null)old.release();
    }
    public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){prepare();}
    public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){fit();}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture t){remember();release();return true;}
    public void onSurfaceTextureUpdated(SurfaceTexture t){}
}
