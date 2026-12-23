package app.mochimo;

import android.animation.ValueAnimator;
import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class Main extends ClipBrowser {
    static final int CLEAN=0,FLOW=1,BOTH=2;
    private static final String[] TOOLS={"Cleanup","Optical flow","Both"};
    private static final int[] TOOL_ICONS={R.drawable.ic_eraser,R.drawable.ic_activity,R.drawable.ic_layers};
    private static final int[] FPS={24,30,48,60,90,120,240}, SLOW={8,4,2,1}, LIMIT={150,350,750};
    private static final float[] LEVEL={.12f,.65f,1.8f,3f};
    private int tab,tool,rate,speed,level,limit,repair,autoCleanLevel,jelly,runIndex,position;
    private boolean audio,autoClean,foreground,saving,showAfter,autoPlay,sample;
    private Uri source,result,saved,watch;
    private Timeline comparison,inspection;
    private File draft;
    private boolean rendering,pendingBatteryPrompt,showBatteryTipNow;
    private String watchTitle="";
    private String report="",title="",description="",error="",jobText="";
    private int percent;
    private int inMs,outMs;
    private boolean trimOpen;
    private String preset="";
    private FrameLayout root,page,hero;
    private View fade;
    private ScrollView scroll;
    private LinearLayout body,header,editor,settings,nav;
    private TextView status,batteryTip,batterySub;
    private ImageView batteryIcon;
    private FrameLayout batteryBadge;
    private ProgressBar progress;
    private Player player;
    private Intro intro;
    private Object back;
    private final int[] scrollY=new int[3];
    private boolean pending(){return draft!=null&&!sample&&saved==null;}
    private boolean busy(){return saving||rendering||RenderService.isRunning();}

    @Override public void onCreate(Bundle state){
        super.onCreate(state);palette();library=new Library(this);
        tool=pref.getInt("tool",BOTH);int oldRate=pref.getInt("fps",2);
        rate=pref.getInt("rate4",oldRate>=2?oldRate+1:oldRate);speed=pref.getInt("speed",3);
        preset=pref.getString("preset","");level=pref.getInt("level",1);limit=pref.getInt("limit",1);repair=pref.getInt("method",0);autoClean=pref.getBoolean("autoClean",false);autoCleanLevel=pref.getInt("autoCleanLevel",2);jelly=pref.getInt("jelly",2);audio=pref.getBoolean("audio",true);
        Window w=getWindow();
        if(Build.VERSION.SDK_INT>=30)w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);w.setNavigationBarColor(Color.TRANSPARENT);
        w.setNavigationBarContrastEnforced(false);
        root=new FrameLayout(this);
        page=new FrameLayout(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                // Size children in the same pass as the system bar and rotation change.
                fitPage(MeasureSpec.getSize(widthSpec),MeasureSpec.getSize(heightSpec));
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        root.addView(page,-1,-1);
        root.setOnApplyWindowInsetsListener((v,in)->{
            if(Build.VERSION.SDK_INT>=30){
                Insets i=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.mandatorySystemGestures());
                v.setPadding(i.left,i.top,i.right,i.bottom);
            }else v.setPadding(in.getSystemWindowInsetLeft(),in.getSystemWindowInsetTop(),in.getSystemWindowInsetRight(),in.getSystemWindowInsetBottom());
            v.post(this::resize);
            return in;
        });
        setContentView(root);

        if(Intent.ACTION_SEND.equals(getIntent().getAction())){
            Uri u=getIntent().getParcelableExtra(Intent.EXTRA_STREAM);if(u!=null&&"content".equals(u.getScheme()))source=u;
        }
        build();
        if(state==null&&source==null&&pref.getBoolean("splash",true)&&ValueAnimator.areAnimatorsEnabled()){
            intro=new Intro(this);root.addView(intro,-1,-1);
        }
        checkForUpdates(false);
    }
    private void remember(){
        if(scroll!=null)scrollY[tab]=scroll.getScrollY();
        if(player!=null){
            player.pause();
            if(tab==0){position=player.playbackPosition();showAfter=player.showingResult();}
            player.suspend();player=null;
        }
    }
    private void navigate(int to){
        if(tab==to&&watch==null){scroll.smoothScrollTo(0,0);return;}
        remember();leaveSelection();watch=null;tab=to;build();
    }
    private void build(){
        page.removeAllViews();root.setBackgroundColor(bg);hero=null;player=null;progress=null;status=null;
        batteryTip=null;batterySub=null;batteryIcon=null;batteryBadge=null;
        scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);
        page.addView(scroll,-1,-1);
        body=stack(false);scroll.addView(body,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        header=stack(true);add(body,header,0);
        editor=stack(false);
        if(tab==0)studio();
        else if(tab==1)clips();
        else preferences();
        add(body,editor,0);
        fade=new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{alpha(bg,0),alpha(bg,235),bg,bg,bg}));
        page.addView(fade,new FrameLayout.LayoutParams(-1,dp(108),Gravity.BOTTOM));
        nav=stack(true);nav.setPadding(dp(7),dp(6),dp(7),dp(6));
        nav.setBackground(edge(card,40,alpha(muted,56)));nav.setElevation(dp(10));
        String[] labels={"Studio","Clips","Settings"};
        int[] icons={R.drawable.ic_clapperboard,R.drawable.ic_gallery_horizontal_end,R.drawable.ic_settings_2};
        for(int i=0;i<3;i++){
            int id=i;boolean here=i==tab;
            LinearLayout item=stack(false);item.setGravity(Gravity.CENTER);
            int tint=here?INK:muted;
            item.addView(image(icons[i],tint),dp(22),dp(22));
            TextView label=text(labels[i],12,tint,true);label.setGravity(Gravity.CENTER);add(item,label,1);
            if(here)item.setBackground(box(accent,32));
            item.setSelected(here);click(item,()->navigate(id));
            nav.addView(item,new LinearLayout.LayoutParams(0,dp(56),1));
        }
        if(tab==1&&watch==null&&selecting)selectionBar(nav);
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        p.bottomMargin=dp(10);page.addView(nav,p);
        resize();syncBack();
        final ScrollView current=scroll;
        scroll.post(()->{if(scroll==current){resize();scroll.scrollTo(0,scrollY[tab]);}});
    }
    private void resize(){
        if(page!=null)fitPage(page.getWidth(),page.getHeight());
        syncBack();
    }
    private void fitPage(int w,int h){
        if(nav==null||body==null||w<1||h<1)return;
        boolean full=player!=null&&player.isExpanded();
        int width=full?w:Math.min(w,dp(632)),pad=full?0:dp(16);
        body.setPadding(pad,full?0:dp(10),pad,full?0:dp(104));
        if(body.getLayoutParams().width!=width){body.getLayoutParams().width=width;body.requestLayout();}
        int barW=Math.min(dp(404),Math.max(1,w-dp(40)));
        if(nav.getLayoutParams().width!=barW){nav.getLayoutParams().width=barW;nav.requestLayout();}
        if(hero!=null){
            int height=Math.max(dp(164),Math.min(dp(264),(width-2*pad)*53/100));
            if(hero.getLayoutParams().height!=height){hero.getLayoutParams().height=height;hero.requestLayout();}
        }
        for(View v:new View[]{header,nav,editor,fade})v.setVisibility(full?View.GONE:View.VISIBLE);
        if(player!=null){
            LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)player.getLayoutParams();
            p.topMargin=full?0:dp(14);player.size(width-2*pad,h);
        }
        if(full)scroll.scrollTo(0,0);
    }
    private void title(String label){
        TextView t=text(label,28,fg,true);t.setTypeface(black);t.setMinHeight(dp(46));grow(header,t);
    }
    private static class RoundFrame extends FrameLayout{
        private final Path clip=new Path();
        private final float r;
        RoundFrame(Style a){super(a);r=a.dp(26);}
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){
            super.onSizeChanged(w,h,ow,oh);
            clip.reset();clip.addRoundRect(0,0,w,h,r,r,Path.Direction.CW);
        }
        @Override protected void dispatchDraw(Canvas c){
            int restore=c.save();c.clipPath(clip);super.dispatchDraw(c);c.restoreToCount(restore);
        }
    }
    private void studio(){
        header.addView(image(R.drawable.mascot,0),dp(46),dp(42));gap(header,6);grow(header,brand(27));
        if(source==null){
            header.addView(coffeePill(()->openUrl(UpdateChecker.COFFEE_URL)));
            hero=new RoundFrame(this);hero.setBackground(box(card,26));hero.setClipToOutline(true);
            ImageView sky=image(light?R.drawable.day:R.drawable.sky,0);sky.setScaleType(ImageView.ScaleType.CENTER_CROP);hero.addView(sky,-1,-1);
            View shade=new View(this);
            GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,light?new int[]{0xe6fff5ff,0x80fff8ff,0x00fffaff}:new int[]{0xad211435,0x5517112c,0x0017112c});
            shade.setBackground(g);hero.addView(shade,-1,-1);
            LinearLayout content=stack(false);
            TextView kicker=text("NEW PROJECT",11,light?0xff70306b:0xffffe99a,true);kicker.setLetterSpacing(.14f);content.addView(kicker);
            TextView prompt=text("Add a clip",26,light?INK:WHITE,true);prompt.setTypeface(black);content.addView(prompt);
            TextView pick=button("Import video",R.drawable.ic_plus,light?INK:WHITE,light?WHITE:INK,this::choose);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.topMargin=dp(14);content.addView(pick,lp);
            FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_VERTICAL|Gravity.START);
            pos.leftMargin=dp(19);hero.addView(content,pos);click(hero,this::choose);add(body,hero,14);
        }else if(!busy()){
            header.addView(iconButton("Change video",R.drawable.ic_replace,this::choose),dp(44),dp(44));
            gap(header,8);header.addView(iconButton("Close project",R.drawable.ic_x,this::closeProject),dp(44),dp(44));
            attachPlayer(source,result,comparison,showAfter,position);
        }
        if(rendering||RenderService.isRunning()){processing();return;}
        if(result!=null||!report.isEmpty())review();
        if(!error.isEmpty()){TextView t=caption(editor,error,12);t.setTextColor(butter);}
        if(saving)return;
        settings=stack(false);add(editor,settings,0);options();
    }
    private void attachPlayer(Uri uri,Uri after,Timeline map,boolean output,int ms){
        player=new Player(this,this::resize);add(body,player,14);
        if(tab==0)player.setRange(inMs,outMs);
        player.open(uri,after,map,output,ms,autoPlay&&foreground);autoPlay=false;
    }
    private void options(){
        settings.removeAllViews();
        pref.edit().putString("preset",preset).putInt("tool",tool).putInt("rate4",rate).putInt("speed",speed).putInt("level",level)
            .putInt("limit",limit).putInt("method",repair).putBoolean("autoClean",autoClean)
            .putInt("autoCleanLevel",autoCleanLevel).putInt("jelly",jelly).putBoolean("audio",audio).apply();
        if(source!=null)trimPanel();
        LinearLayout presets=stack(true);
        presets.setBackground(edge(card,17,alpha(muted,28)));
        presets.setPadding(dp(13),dp(10),dp(12),dp(10));presets.setMinimumHeight(dp(51));
        presets.addView(image(R.drawable.ic_wand_sparkles,rose),dp(21),dp(21));gap(presets,9);
        grow(presets,text("Anime presets",15,fg,true));
        presets.addView(text(preset.isEmpty()?"Choose":preset,13,muted,true));gap(presets,6);
        presets.addView(image(R.drawable.ic_chevron_right,muted),dp(16),dp(16));
        click(presets,this::presets);add(settings,presets,14);
        LinearLayout head=stack(true);grow(head,text("Processing mode",18,fg,true));
        TextView help=text("How it works",12,muted,true);help.setMinHeight(dp(40));click(help,this::guide);head.addView(help);
        add(settings,head,10);
        LinearLayout modes=stack(true);add(settings,modes,3);
        for(int i=0;i<3;i++){
            final int id=i;boolean active=tool==i;
            int tint=new int[]{rose,butter,light?0xff6640bc:0xffb4a8ff}[i];
            FrameLayout tile=new FrameLayout(this);
            tile.setBackground(edge(active?mix(card,accent,0.22f):card,20,active?accent:alpha(muted,18)));
            LinearLayout center=stack(false);center.setGravity(Gravity.CENTER);center.setPadding(dp(1),dp(13),dp(1),dp(11));
            center.addView(image(TOOL_ICONS[i],tint),dp(27),dp(27));
            TextView name=text(TOOLS[i],13,fg,true);name.setGravity(Gravity.CENTER);add(center,name,6);
            tile.addView(center,-1,-2);
            if(active)tick(tile);
            tile.setSelected(active);click(tile,()->{preset="";tool=id;options();});if(i>0)gap(modes,8);grow(modes,tile);
        }
        caption(settings,new String[]{"Drop repeated frames without creating new ones.",
            "Smooth motion without removing repeated frames.","Clean up repeats, then smooth the motion."}[tool],9);
        if(tool!=FLOW){
            LinearLayout clean=panel(settings,16);heading(clean,"Frame cleanup",R.drawable.ic_eraser,rose);
            if(tool==BOTH){
                choices(clean,new String[]{"Repair","Remove"},repair,i->repair=i);
                caption(clean,repair==0?"Fill short freezes and keep the original timing.":"Drop repeats to shorten the clip.",7);
            }
            add(clean,text("Detection sensitivity",14,fg,true),14);
            choices(clean,new String[]{"Low","Medium","High","Extreme"},level,i->level=i);
            if(level==3)caption(clean,"Extreme can remove tiny movements like blinks.",8).setTextColor(butter);
            if(tool==BOTH&&repair==0){
                add(clean,text("Longest freeze to repair",14,fg,true),14);
                choices(clean,new String[]{"0.15 s","0.35 s","0.75 s"},limit,i->limit=i);
            }
            if(source!=null)add(clean,button("Scan repeats",R.drawable.ic_scan_line,alpha(rose,34),muted,()->runTask(true,false)),14);
        }
        if(tool!=CLEAN){
            LinearLayout flow=panel(settings,14);heading(flow,"Optical flow",R.drawable.ic_activity,butter);
            add(flow,text("Playback speed",14,fg,true),13);
            choices(flow,new String[]{"⅛×","¼×","½×","1×"},speed,i->speed=i);
            add(flow,text("Frame rate  ·  fps",14,fg,true),14);
            String[] rates=new String[FPS.length];
            for(int i=0;i<rates.length;i++)rates[i]=Integer.toString(FPS[i]);
            choices(flow,rates,rate,i->rate=i);
            add(flow,text("Twixtor quality",14,fg,true),14);
            choices(flow,new String[]{"Fast","Balanced","Silky","Ultra"},jelly,i->jelly=i);
            caption(flow,new String[]{
                "144 px flow · 3 levels — fastest previews.",
                "208 px flow · 3 levels — smooth & lightweight.",
                "288 px flow + occlusion blend (recommended).",
                "400 px flow + occlusion blend — highest detail."}[jelly],6);
            toggle(flow,"Auto-clean after flow",autoClean,value->{preset="";autoClean=value;options();});
            if(autoClean){
                caption(flow,"Fuses Pass-2 Cleanup directly in memory — zero dead frames, no re-encode.",6);
                choices(flow,new String[]{"Medium","High","Extreme"},Math.max(0,Math.min(2,autoCleanLevel-1)),i->autoCleanLevel=i+1);
            }
            if(soundAllowed())toggle(flow,"Keep AAC audio",audio,value->{audio=value;options();});
        }
        if(source!=null){
            caption(settings,soundAllowed()&&audio?"MP4   ·   Original size   ·   AAC if available":"MP4   ·   Original size   ·   Silent",14);
            LinearLayout action=stack(true);add(settings,action,12);
            grow(action,button("Preview 2s",R.drawable.ic_play,card,fg,()->runTask(false,true)));gap(action,10);
            grow(action,button("Render",R.drawable.ic_sparkles,accent,INK,()->runTask(false,false)));
            caption(settings,"Review the result before saving to your gallery.",9);
        }
    }
    private void presets(){
        String[] labels={"Twixtor 1-Tap","Dialogue","Action","Slow motion","Flow 120","Twixtor ¼×","Cleanup"};
        String[] specs={"⅛× · 240 · Ultra","48 fps  ·  1×","60 fps  ·  1×","60 fps  ·  ½×","120 fps  ·  1×","60 fps  ·  ¼×","Source pace"};
        int[] icons={R.drawable.ic_sparkles,R.drawable.ic_film,R.drawable.ic_fast_forward,R.drawable.ic_clock_3,R.drawable.ic_wand_sparkles,R.drawable.ic_activity,R.drawable.ic_eraser};
        String[] detail={"Remove (Extreme) → ⅛× 240 fps → Ultra flow → Auto-clean (High) in 1 pass.",
            "Keep held poses and speech timing.",
            "Fill short gaps up to 0.15 s. Keep small changes in the line art.",
            "Repair gaps up to 0.35 s, then slow the scene to half speed.",
            "Repair repeats up to 0.35 s for silky 120 fps anime edits.",
            "Ultra-smooth quarter-speed flow with Silky quality.",
            "Remove repeats without generating new frames."};
        LinearLayout rows=stack(false);rows.setPadding(dp(18),dp(18),dp(18),dp(18));
        heading(rows,"Anime presets",R.drawable.ic_wand_sparkles,rose);
        ScrollView content=new ScrollView(this);content.setVerticalScrollBarEnabled(false);content.addView(rows,-1,-2);
        AlertDialog sheet=showSheet(content);
        for(int n=0;n<labels.length;n++){
            final int i=n;LinearLayout option=stack(false);
            option.setBackground(labels[i].equals(preset)?edge(bg,20,accent):box(bg,20));
            option.setPadding(dp(14),dp(13),dp(14),dp(13));
            add(rows,option,10);
            LinearLayout line=stack(true);
            line.addView(image(icons[i],rose),dp(20),dp(20));gap(line,8);
            grow(line,text(labels[i],16,fg,true));line.addView(text(specs[i],12,muted,true));add(option,line,0);
            caption(option,detail[i],5);
            click(option,()->{
                sheet.dismiss();preset=labels[i];
                if(i==0){tool=BOTH;repair=1;level=3;speed=0;rate=6;jelly=3;autoClean=true;autoCleanLevel=2;}
                else if(i==1){tool=FLOW;level=1;limit=1;repair=0;speed=3;rate=2;jelly=1;autoClean=false;}
                else if(i==2){tool=BOTH;level=0;limit=0;repair=0;speed=3;rate=3;jelly=2;autoClean=false;}
                else if(i==3){tool=BOTH;level=1;limit=1;repair=0;speed=2;rate=3;jelly=2;autoClean=false;}
                else if(i==4){tool=BOTH;level=0;limit=1;repair=0;speed=3;rate=5;jelly=2;autoClean=false;}
                else if(i==5){tool=BOTH;level=0;limit=1;repair=0;speed=1;rate=3;jelly=2;autoClean=false;}
                else{tool=CLEAN;level=1;limit=1;repair=0;speed=3;rate=3;autoClean=false;}
                options();
            });
        }
    }
    private void trimPanel(){
        String range=Player.clock(inMs)+" – "+(outMs==0?"end":Player.clock(outMs));
        LinearLayout top=stack(true);top.setMinimumHeight(dp(46));
        top.addView(image(R.drawable.ic_scissors,rose),dp(20),dp(20));gap(top,8);
        grow(top,text("Trim & loop",15,fg,true));
        top.addView(text(inMs==0&&outMs==0?"Full clip":range,12,muted,true));
        ImageView arrow=image(R.drawable.ic_chevron_right,muted);arrow.setRotation(trimOpen?90:0);
        top.addView(arrow,dp(18),dp(18));click(top,()->{trimOpen=!trimOpen;options();});add(settings,top,6);
        if(!trimOpen)return;
        LinearLayout row=stack(true);add(settings,row,0);
        grow(row,button("Set In",0,card,fg,()->mark(true)));gap(row,6);
        grow(row,button("Set Out",0,card,fg,()->mark(false)));gap(row,6);
        grow(row,button("Reset",0,card,muted,()->{inMs=outMs=0;player.setRange(0,0);options();}));
        caption(settings,"Seek in the original, then set the bounds. Playback loops and Render uses this range.",7);
    }
    private void mark(boolean first){
        int p=player.mark();
        if(p<0){Toast.makeText(this,"Wait for the original video or switch to Before.",Toast.LENGTH_SHORT).show();return;}
        int a=first?p:inMs,b=first?(outMs==0?player.endTime():outMs):p;
        if(b-a<100){Toast.makeText(this,"Set Out at least 0.1 s after In.",Toast.LENGTH_SHORT).show();return;}
        if(first)inMs=p;else outMs=p;
        player.setRange(inMs,outMs);options();
    }
    private int mode(){return tool==CLEAN?3:tool==FLOW?0:repair+1;}
    private boolean soundAllowed(){return mode()<2&&SLOW[speed]==1&&!autoClean;}
    private static int mix(int a,int b,float t){
        return Color.rgb((int)(Color.red(a)*(1-t)+Color.red(b)*t),(int)(Color.green(a)*(1-t)+Color.green(b)*t),(int)(Color.blue(a)*(1-t)+Color.blue(b)*t));
    }
    private void tick(FrameLayout parent){
        ImageView check=image(R.drawable.ic_check,INK);check.setPadding(dp(3),dp(3),dp(3),dp(3));check.setBackground(box(accent,10));
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(18),dp(18),Gravity.END|Gravity.TOP);
        p.topMargin=p.rightMargin=dp(7);parent.addView(check,p);
    }
    interface Setter{void set(int i);}
    private void choices(LinearLayout l,String[] labels,int selected,Setter set){
        LinearLayout group=stack(true);group.setBackground(box(bg,16));
        group.setPadding(dp(4),dp(4),dp(4),dp(4));add(l,group,8);
        for(int i=0;i<labels.length;i++){
            final int id=i;
            TextView v=text(labels[i],labels.length>3?13:14,i==selected?INK:fg,true);
            v.setGravity(Gravity.CENTER);v.setMinHeight(dp(40));v.setSelected(i==selected);
            v.setMaxLines(1);v.setAutoSizeTextTypeUniformWithConfiguration(10,labels.length>3?13:14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            if(i==selected)v.setBackground(box(accent,13));click(v,()->{set.set(id);if(tab==0){preset="";options();}});grow(group,v);
        }
    }
    interface Toggle{void change(boolean b);}
    private void toggle(LinearLayout l,String name,boolean value,Toggle handler){
        Switch sw=new Switch(this);sw.setText(name);sw.setTextColor(fg);sw.setTextSize(15);sw.setTypeface(bold);sw.setMinHeight(dp(48));
        sw.setChecked(value);sw.setThumbTintList(ColorStateList.valueOf(WHITE));
        sw.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{accent,alpha(muted,65)}));
        sw.setOnCheckedChangeListener((v,b)->handler.change(b));add(l,sw,8);
    }
    private void guide(){
        infoDialog(R.drawable.ic_sparkles,butter,"Choose a mode",
            "Cleanup removes repeated frames at the source pace. The clip gets shorter.\n\nOptical flow changes speed or frame rate without dropping duplicates first.\n\nBoth repairs short freezes or removes repeats before interpolation.\n\nPreview renders a silent sample. Render processes the selected range or the full clip. Only Save video adds it to your gallery.",
            "Got it");
    }
    private void devRow(LinearLayout parent,int iconBg,int iconRes,int iconTint,String label,String sub,Runnable onTap){
        LinearLayout row=stack(true);
        row.setBackground(box(bg,16));
        row.setPadding(dp(11),dp(10),dp(12),dp(10));
        row.setMinimumHeight(dp(56));
        FrameLayout badge=new FrameLayout(this);
        badge.setBackground(box(iconBg,19));
        badge.addView(image(iconRes,iconTint),new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
        row.addView(badge,dp(38),dp(38));
        gap(row,11);
        LinearLayout info=stack(false);
        grow(row,info);
        add(info,text(label,15,fg,true),0);
        TextView meta=text(sub,12,muted,false);meta.setMaxLines(1);meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        add(info,meta,2);
        row.addView(image(R.drawable.ic_chevron_right,muted),dp(16),dp(16));
        click(row,onTap);
        add(parent,row,8);
    }
    private void checkForUpdates(boolean manual){
        if(manual)Toast.makeText(this,"Checking for updates…",Toast.LENGTH_SHORT).show();
        UpdateChecker.checkAsync(this,manual,new UpdateChecker.Callback(){
            @Override public void onUpdate(UpdateChecker.Release rel,String current){
                if(!manual&&busy())return;
                updateDialog(rel,current,()->pref.edit().putString("skippedVersion",rel.tag).apply());
            }
            @Override public void onUpToDate(String current){
                infoDialog(R.drawable.ic_check,accent,"You're up to date",
                    "MochiMo v"+current+" is the latest available version.","OK");
            }
            @Override public void onError(String message){
                infoDialog(R.drawable.ic_refresh,butter,"Update check unavailable",message,"OK");
            }
        });
    }
    private void preferences(){
        title("Settings");
        String ver=UpdateChecker.currentVersion(this);
        LinearLayout dev=panel(editor,14);
        heading(dev,"Developer",R.drawable.ic_user,rose);
        devRow(dev,alpha(fg,20),R.drawable.ic_github,fg,"Kouxik","github.com/kouxik",()->openUrl(UpdateChecker.DEV_URL));
        devRow(dev,alpha(accent,32),R.drawable.ic_code,accent,"Project repository","github.com/kouxik/MochiMo",()->openUrl(UpdateChecker.REPO_URL));
        devRow(dev,0xffffdd00,R.drawable.ic_bmc_cup,0,"Buy me a coffee","buymeacoffee.com/kouxik",()->openUrl(UpdateChecker.COFFEE_URL));
        devRow(dev,alpha(butter,30),R.drawable.ic_refresh,butter,"Check for updates","Current version  ·  v"+ver,()->checkForUpdates(true));
        LinearLayout look=panel(editor,14);
        heading(look,"Appearance",light?R.drawable.ic_sun:R.drawable.ic_moon,rose);
        choices(look,new String[]{"Dark","Light","Device"},appearance,i->{
            remember();pref.edit().putInt("appearance",i).apply();palette();build();
        });
        LinearLayout panel=panel(editor,14);
        heading(panel,"Color theme",R.drawable.ic_palette,rose);
        caption(panel,"Choose a palette for the whole app.",5);
        for(int i=0;i<colors.length;i++){
            int id=i;int[] c=palettes()[i];
            LinearLayout row=stack(true);row.setPadding(dp(12),dp(10),dp(12),dp(10));row.setMinimumHeight(dp(57));
            row.setBackground(edge(c[0],17,theme==i?accent:alpha(c[4],38)));
            grow(row,text(names[i],15,fg,true));
            for(int j:new int[]{1,2,3,5}){View sw=new View(this);sw.setBackground(edge(c[j],12,alpha(fg,32)));row.addView(sw,dp(20),dp(20));gap(row,4);}
            ImageView check=image(R.drawable.ic_check,accent);check.setVisibility(theme==i?View.VISIBLE:View.INVISIBLE);
            gap(row,4);row.addView(check,dp(20),dp(20));row.setSelected(theme==i);
            click(row,()->themeChange(id,-1));add(panel,row,10);
        }
        LinearLayout accentPanel=panel(editor,14);
        heading(accentPanel,"Button accent",R.drawable.ic_sliders_horizontal,butter);
        LinearLayout swatches=stack(true);add(accentPanel,swatches,12);
        String[] labels={"Lavender","Coral","Butter","Mint","Sky"};
        for(int i=0;i<accents.length;i++){
            int id=i;FrameLayout tile=new FrameLayout(this);tile.setContentDescription(labels[i]);
            ImageView sw=image(R.drawable.ic_check,INK);if(accent!=accents[i])sw.setImageDrawable(null);
            sw.setPadding(dp(8),dp(8),dp(8),dp(8));sw.setBackground(box(accents[i],22));
            tile.setSelected(accent==accents[i]);tile.addView(sw,new FrameLayout.LayoutParams(dp(38),dp(38),Gravity.CENTER));
            click(tile,()->themeChange(theme,id));
            swatches.addView(tile,new LinearLayout.LayoutParams(0,dp(48),1));
        }
        if(custom>=0)add(accentPanel,button("Use theme accent",0,bg,muted,()->themeChange(theme,-1)),10);
        LinearLayout misc=panel(editor,14);heading(misc,"Playback & startup",R.drawable.ic_sparkles,rose);
        toggle(misc,"Autoplay results",pref.getBoolean("auto",true),v->pref.edit().putBoolean("auto",v).apply());
        toggle(misc,"Animated welcome",pref.getBoolean("splash",true),v->pref.edit().putBoolean("splash",v).apply());
        boolean unrestricted=batteryUnrestricted();
        LinearLayout bRow=stack(true);
        bRow.setBackground(box(bg,16));
        bRow.setPadding(dp(11),dp(10),dp(12),dp(10));
        bRow.setMinimumHeight(dp(56));
        batteryBadge=new FrameLayout(this);
        batteryBadge.setBackground(box(alpha(unrestricted?accent:butter,32),19));
        batteryIcon=image(R.drawable.ic_activity,unrestricted?accent:butter);
        batteryBadge.addView(batteryIcon,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
        bRow.addView(batteryBadge,dp(38),dp(38));
        gap(bRow,11);
        LinearLayout bInfo=stack(false);
        grow(bRow,bInfo);
        add(bInfo,text("Background processing",15,fg,true),0);
        batterySub=text(unrestricted?"Unrestricted · runs at full speed":"Optimized · tap to allow unrestricted",12,muted,false);
        batterySub.setMaxLines(1);batterySub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        add(bInfo,batterySub,2);
        bRow.addView(image(R.drawable.ic_chevron_right,muted),dp(16),dp(16));
        click(bRow,this::requestBatteryOptimization);
        add(misc,bRow,8);
        caption(editor,"MochiMo   ·   v"+ver+"   ·   Made by Kouxik",18);
    }
    private boolean batteryUnrestricted(){
        PowerManager pm=(PowerManager)getSystemService(Context.POWER_SERVICE);
        return pm==null||pm.isIgnoringBatteryOptimizations(getPackageName());
    }
    private void askBatteryPermissionOnce(){
        if(batteryUnrestricted()||pref.getBoolean("askedBattery",false))return;
        requestBatteryOptimization();
    }
    private void requestBatteryOptimization(){
        if(batteryUnrestricted()){
            try{startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}
            catch(Exception e){Toast.makeText(this,"Background processing is already unrestricted",Toast.LENGTH_SHORT).show();}
            return;
        }
        pref.edit().putBoolean("askedBattery",true).apply();
        try{
            Intent i=new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:"+getPackageName()));
            startActivity(i);
        }catch(Exception e){
            try{startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}
            catch(Exception ignored){Toast.makeText(this,"Open App Info → Battery → Unrestricted",Toast.LENGTH_LONG).show();}
        }
    }
    private void syncBatteryUi(){
        boolean unrestricted=batteryUnrestricted();
        if(batteryTip!=null)batteryTip.setVisibility(showBatteryTipNow&&!unrestricted?View.VISIBLE:View.GONE);
        if(batterySub!=null)batterySub.setText(unrestricted?"Unrestricted · runs at full speed":"Optimized · tap to allow unrestricted");
        if(batteryBadge!=null)batteryBadge.setBackground(box(alpha(unrestricted?accent:butter,32),19));
        if(batteryIcon!=null)batteryIcon.setColorFilter(unrestricted?accent:butter);
    }
    private void themeChange(int id,int highlight){
        remember();pref.edit().putInt("theme",id).putInt("accent",highlight).apply();palette();build();
    }
    void refreshLibrary(boolean top){
        if(tab!=1||watch!=null)return;
        remember();if(top)scrollY[1]=0;build();
    }
    void openClip(Library.Clip item){
        remember();watch=item.uri;watchTitle=item.name;autoPlay=true;build();scroll.post(()->scroll.scrollTo(0,0));
    }
    void editClip(Uri uri){
        if(busy()){Toast.makeText(this,"Studio is processing a video",Toast.LENGTH_SHORT).show();return;}
        guard(()->load(uri));
    }
    boolean inUse(Uri uri){return uri.equals(source);}
    void deleted(Uri uri){
        if(uri.equals(saved))saved=null;
        if(uri.equals(watch)){remember();watch=null;build();}
    }
    void shareVideos(ArrayList<Uri> files){
        if(files.size()==1){send(files.get(0));return;}
        if(files.isEmpty())return;
        Intent i=new Intent(Intent.ACTION_SEND_MULTIPLE).setType("video/mp4")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM,files).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData data=ClipData.newRawUri("MochiMo",files.get(0));
        for(int j=1;j<files.size();j++)data.addItem(new ClipData.Item(files.get(j)));
        i.setClipData(data);
        startActivity(Intent.createChooser(i,"Share clips"));
    }
    private void clips(){
        if(watch!=null){
            header.addView(iconButton("Back to clips",R.drawable.ic_arrow_left,()->navigate(1)),dp(44),dp(44));gap(header,10);title(watchTitle);
            attachPlayer(watch,null,null,false,0);
            add(editor,button("Edit in Studio",R.drawable.ic_wand_sparkles,accent,INK,()->editClip(watch)),14);
            add(editor,button("Share video",R.drawable.ic_share_2,card,fg,()->send(watch)),16);return;
        }
        List<Library.Clip> list=library.clips();
        if(!list.isEmpty()){showClips(header,editor,list);return;}
        resetBrowser();title("Clips");
        caption(editor,"Videos you save to Movies/MochiMo appear here.",6);
        if(list.isEmpty()){
            LinearLayout empty=panel(editor,22);empty.setGravity(Gravity.CENTER);
            empty.addView(image(R.drawable.mascot,0),dp(130),dp(120));
            empty.addView(text("No saved clips yet",20,fg,true));
            TextView hint=caption(empty,"Render your video in Studio, then tap Save video.",6);hint.setGravity(Gravity.CENTER);
            add(empty,button("Open Studio",R.drawable.ic_clapperboard,accent,INK,()->navigate(0)),18);
        }
    }
    private void review(){
        LinearLayout panel=panel(editor,12);
        if(result!=null){
            heading(panel,sample?"Sample preview":saved!=null?"Saved to gallery":"Ready to save",
                saved==null?R.drawable.ic_sparkles:R.drawable.ic_check,butter);
            caption(panel,description,6);
            if(!sample){
                TextView save=button(saving?"Saving…":saved==null?"Save video":"Share video",
                    saved==null?R.drawable.ic_download:R.drawable.ic_share_2,accent,INK,()->{if(saved!=null)send(saved);else saveVideo();});
                save.setEnabled(!busy());add(panel,save,12);
            }
        }
        if(!report.isEmpty()){
            add(panel,text(report,14,fg,true),result==null?0:10);
            if(inspection!=null&&!inspection.runs.isEmpty()){
                TextView find=button("Find freeze",R.drawable.ic_scan_line,bg,muted,this::inspect);
                find.setId(android.R.id.button2);add(panel,find,10);
            }
        }
    }
    private void inspect(){
        if(inspection==null||inspection.runs.isEmpty()||player==null)return;
        int n=inspection.runs.size();Timeline.Run r=inspection.runs.get(runIndex);
        player.inspect((int)((inspection.offset+r.from)/1000));
        TextView find=editor.findViewById(android.R.id.button2);
        find.setText("Next freeze   "+(runIndex+1)+" / "+n);runIndex=(runIndex+1)%n;scroll.smoothScrollTo(0,0);
    }
    private void choose(){
        if(busy())return;
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"),9);
    }
    @Override protected void onActivityResult(int code,int resultCode,Intent data){
        super.onActivityResult(code,resultCode,data);
        if(code==9&&resultCode==RESULT_OK&&data!=null){
            Uri uri=data.getData();if(uri!=null&&"content".equals(uri.getScheme()))guard(()->load(uri));
        }
    }
    private void guard(Runnable go){
        if(!pending()){go.run();return;}
        confirmDialog(R.drawable.ic_trash_2,rose,"Discard unsaved video?",
            "Save video adds this render to your gallery. Discarding it keeps your original clip.",
            "Keep editing","Discard",true,go);
    }
    private void closeProject(){guard(()->load(null));}
    private void clearDraft(){
        if(draft!=null)draft.delete();
        draft=null;result=null;saved=null;comparison=null;description="";showAfter=false;sample=false;
    }
    private void load(Uri uri){
        remember();leaveSelection();watch=null;clearDraft();inspection=null;source=uri;inMs=outMs=0;trimOpen=false;report="";error="";position=0;scrollY[0]=0;tab=0;build();
    }
    private void processing(){
        LinearLayout p=panel(editor,20);p.setGravity(Gravity.CENTER);
        p.addView(image(R.drawable.mascot,0),dp(116),dp(104));
        p.addView(text(jobText,21,fg,true));
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(accent));progress.setProgress(percent);add(p,progress,14);
        status=text(percent+"%",14,muted,true);status.setGravity(Gravity.CENTER);add(p,status,8);
        caption(p,"You can switch to other apps — progress stays in your notifications.",12).setGravity(Gravity.CENTER);
        if(showBatteryTipNow&&!batteryUnrestricted()){
            batteryTip=text("Battery optimized · tap for full background speed",12,butter,true);
            batteryTip.setGravity(Gravity.CENTER);batteryTip.setMinHeight(dp(34));
            click(batteryTip,this::requestBatteryOptimization);
            add(p,batteryTip,6);
        }
        add(p,button("Cancel",R.drawable.ic_x,bg,muted,this::cancel),16);
    }
    private void cancel(){
        if(!rendering&&!RenderService.isRunning())return;
        confirmDialog(R.drawable.ic_x,butter,"Cancel processing?",
            "Your current render progress will be lost.",
            "Continue","Cancel job",true,RenderService::cancelActive);
    }
    private void runTask(boolean scan,boolean preview){
        if(source==null||busy()||player==null)return;
        if(!scan&&pending())guard(()->begin(scan,preview));else begin(scan,preview);
    }
    private boolean askNotificationPermission(){
        if(Build.VERSION.SDK_INT>=33&&!pref.getBoolean("askedNotif",false)){
            if(checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                pref.edit().putBoolean("askedNotif",true).apply();
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},12);
                return true;
            }
        }
        return false;
    }
    @Override public void onRequestPermissionsResult(int code,String[] perms,int[] results){
        super.onRequestPermissionsResult(code,perms,results);
        if(code==12&&pendingBatteryPrompt){
            pendingBatteryPrompt=false;
            root.postDelayed(()->{if(!isFinishing()&&!isDestroyed())askBatteryPermissionOnce();},250);
        }
    }
    private void begin(boolean scan,boolean preview){
        boolean askedNotif=askNotificationPermission();
        if(!scan&&!batteryUnrestricted()&&!pref.getBoolean("shownBatteryTip",false)){
            showBatteryTipNow=true;
            pref.edit().putBoolean("shownBatteryTip",true).apply();
        }else showBatteryTipNow=false;
        int pos=player.sourcePosition();remember();
        if(!scan){clearDraft();position=pos;}
        int method=mode(),fps=FPS[rate],slow=tool==CLEAN?1:SLOW[speed];
        float sensitivity=LEVEL[level];boolean sound=audio;
        String label=(preset.isEmpty()?TOOLS[tool]:preset)+(tool==CLEAN?"":" · "+fps+" fps");
        int from=preview&&pos>=inMs&&(outMs==0||pos<outMs-100)?pos:inMs;
        int limitMs=tool==BOTH&&repair==0?LIMIT[limit]:350;
        float cleanThresh=(!scan&&tool!=CLEAN&&autoClean)?LEVEL[Math.max(1,Math.min(3,autoCleanLevel))]:0f;
        int jellyMode=tool==CLEAN?0:jelly;
        rendering=true;
        jobText=scan?"Scanning frames":preview?"Creating preview":"Rendering video";
        percent=0;error="";scrollY[0]=0;build();
        RenderService.startJob(this,source,scan,preview,from,outMs,limitMs,cleanThresh,jellyMode,fps,slow,method,sensitivity,sound,label,pos);
        if(!scan&&!batteryUnrestricted()&&!pref.getBoolean("askedBattery",false)){
            if(askedNotif)pendingBatteryPrompt=true;
            else root.postDelayed(()->{if(!isFinishing()&&!isDestroyed())askBatteryPermissionOnce();},250);
        }
    }
    private void syncService(){
        RenderService.JobState st=RenderService.current;
        if(st==null)return;
        if(st.running){
            rendering=true;
            jobText=st.jobText;
            percent=st.percent;
            if(progress!=null&&status!=null){
                progress.setProgress(st.percent);
                long sec=(SystemClock.elapsedRealtime()-st.beganMs)*(100-st.percent)/Math.max(1,st.percent)/1000;
                status.setText(st.percent+"%"+(st.method==0?"":"  ·  "+st.duplicates+" repeats")+(st.percent>=5?"  ·  ~"+sec+"s left":""));
            }else if(tab==0){remember();build();}
            return;
        }
        if(st.finished){
            RenderService.current=null;
            rendering=false;
            showBatteryTipNow=false;
            if(isFinishing()||isDestroyed()){
                if(st.draft!=null&&st.draft.exists())st.draft.delete();
                return;
            }
            if(st.error!=null&&!st.error.isEmpty()){
                error=st.error;
            }else{
                error="";
                inspection=st.timeline;runIndex=0;
                report=st.report;
                if(!st.scan){
                    result=st.output;draft=st.draft;comparison=st.timeline;sample=st.preview;
                    showAfter=true;position=0;title=st.label;description=st.description;
                    autoPlay=foreground&&pref.getBoolean("auto",true);
                }else{position=st.origPos;showAfter=false;}
            }
            returnStudio();
        }
    }
    private void finishJob(){rendering=false;}
    private void returnStudio(){
        if(tab==0){remember();scrollY[0]=0;build();}
        else{autoPlay=false;scrollY[0]=0;Toast.makeText(this,error.isEmpty()?"Result ready in Studio":error,Toast.LENGTH_SHORT).show();}
    }
    private void saveVideo(){
        if(busy()||!pending())return;
        saving=true;error="";remember();build();
        File f=draft;String name=title;
        new Thread(()->{
            try{
                Uri uri=library.save(f,name);
                runOnUiThread(()->{saving=false;if(isDestroyed())return;saved=uri;
                    if(tab==0){remember();build();}else if(tab==1&&watch==null){remember();build();}
                    Toast.makeText(this,"Saved to Movies/MochiMo",Toast.LENGTH_SHORT).show();});
            }catch(Exception e){
                runOnUiThread(()->{saving=false;if(isDestroyed())return;
                    error="Could not save. Check free space and try again.";returnStudio();});
            }
        },"MochiMo-save").start();
    }
    private void send(Uri file){
        Intent send=new Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM,file)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send,"Share video"));
    }
    private boolean intercept(){return tab!=0||source!=null||busy();}
    private void syncBack(){
        if(Build.VERSION.SDK_INT>=33)BackApi.update(this,intercept());
    }
    @android.annotation.TargetApi(33)
    private static class BackApi {
        static void update(Main a,boolean enabled){
            if(enabled&&a.back==null){
                android.window.OnBackInvokedCallback cb=a::goBack;
                a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,cb);a.back=cb;
            }else if(!enabled&&a.back!=null){
                a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback)a.back);a.back=null;
            }
        }
    }
    private void goBack(){
        if(player!=null&&player.isExpanded()){player.collapse();return;}
        if(watch!=null){navigate(1);return;}
        if(tab==1&&exitBrowserMode())return;
        if(tab!=0){navigate(0);return;}
        if(rendering||RenderService.isRunning()){moveTaskToBack(true);return;}
        if(saving){Toast.makeText(this,"Saving video…",Toast.LENGTH_SHORT).show();return;}
        if(source!=null){closeProject();return;}
        super.onBackPressed();
    }
    @Override public void onBackPressed(){goBack();}
    @Override public void onConfigurationChanged(android.content.res.Configuration cfg){
        super.onConfigurationChanged(cfg);
        if(appearance==2&&light!=((cfg.uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_NO)){remember();palette();build();}
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;
        RenderService.setListener(this::syncService);
        syncService();
        syncBatteryUi();
    }
    @Override protected void onPause(){
        foreground=false;
        RenderService.setListener(null);
        if(player!=null)player.pause();
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(Build.VERSION.SDK_INT>=33)BackApi.update(this,false);
        RenderService.setListener(null);
        if(player!=null)player.suspend();
        if(!saving&&!RenderService.isRunning())clearDraft();
        super.onDestroy();
    }
}
