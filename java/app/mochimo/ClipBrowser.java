package app.mochimo;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.text.*;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import app.mochimo.Library.Clip;

abstract class ClipBrowser extends Style {
    Library library;
    final ExecutorService thumbs=Executors.newSingleThreadExecutor();
    private final ExecutorService writes=Executors.newSingleThreadExecutor();
    private final LruCache<Uri,Bitmap> cache=new LruCache<Uri,Bitmap>(6*1024*1024){
        protected int sizeOf(Uri uri,Bitmap bitmap){return bitmap.getByteCount();}
    };
    private final LinkedHashSet<Uri> selected=new LinkedHashSet<>();
    private final List<Clip> visible=new ArrayList<>();
    private static final String[] ORDER={"Newest","Oldest","Name","Largest"};
    private String query="";
    private boolean favorites,writing;
    boolean selecting;
    abstract void refreshLibrary(boolean top);
    abstract void openClip(Clip item);
    abstract void editClip(Uri uri);
    abstract boolean inUse(Uri uri);
    abstract void deleted(Uri uri);
    abstract void shareVideos(ArrayList<Uri> videos);

    private void notice(String message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
    void leaveSelection(){selecting=false;selected.clear();}
    void resetBrowser(){leaveSelection();query="";favorites=false;}
    boolean exitBrowserMode(){
        if(selecting)leaveSelection();
        else if(!query.isEmpty())query="";
        else if(favorites)favorites=false;
        else return false;
        refreshLibrary(false);return true;
    }
    private void select(Uri uri){
        selecting=true;
        if(!selected.add(uri))selected.remove(uri);
        refreshLibrary(false);
    }
    private void action(LinearLayout nav,String label,int icon,boolean enabled,Runnable tap){
        LinearLayout key=stack(false);key.setGravity(Gravity.CENTER);
        key.setPadding(dp(4),dp(2),dp(4),dp(2));
        int tint=icon==R.drawable.ic_trash?rose:fg;
        key.addView(image(icon,tint),dp(21),dp(21));
        TextView t=text(label,11,tint,true);t.setGravity(Gravity.CENTER);t.setMaxLines(1);
        t.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(3);
        key.addView(t,lp);
        if(enabled)click(key,tap);else key.setAlpha(.4f);
        nav.addView(key,new LinearLayout.LayoutParams(0,dp(56),1));
    }
    void selectionBar(LinearLayout nav){
        nav.removeAllViews();
        boolean all=selected.size()==visible.size();
        action(nav,all?"Clear":"Select all",R.drawable.ic_square_check_big,!visible.isEmpty(),()->{
            selected.clear();if(!all)for(Clip c:visible)selected.add(c.uri);refreshLibrary(false);
        });
        action(nav,"Share",R.drawable.ic_share_2,!selected.isEmpty(),()->shareVideos(new ArrayList<>(selected)));
        action(nav,"Rename",R.drawable.ic_pencil,selected.size()==1,()->{
            for(Clip c:visible)if(selected.contains(c.uri)){rename(c);return;}
        });
        action(nav,"Delete",R.drawable.ic_trash,!selected.isEmpty(),()->confirmDelete(new ArrayList<>(selected)));
    }
    private void input(String title,String hint,String original,String button,Consumer<String> accept){
        inputDialog(title,hint,original,button,button.equals("Rename"),accept);
    }
    private void rename(Clip item){
        input("Rename clip","Clip name",item.name,"Rename",name->{
            if(writing)return;
            writing=true;
            writes.execute(()->{
                boolean ok=library.rename(item.uri,name);
                runOnUiThread(()->{
                    writing=false;if(isDestroyed())return;
                    if(ok){leaveSelection();query="";refreshLibrary(false);}
                    notice(ok?"Clip renamed":"Could not rename this video. Check Gallery and try again.");
                });
            });
        });
    }
    private void confirmDelete(ArrayList<Uri> items){
        if(items.isEmpty()||writing)return;
        for(Uri uri:items)if(inUse(uri)){notice("Close this clip in Studio before deleting it.");return;}
        String count=items.size()==1?"1 clip":items.size()+" clips";
        confirmDialog(R.drawable.ic_trash_2,rose,"Delete "+count+"?",
            "This permanently deletes the selected videos from your phone, including Gallery. This cannot be undone.",
            "Cancel","Delete",true,()->{
                if(writing)return;
                writing=true;
                writes.execute(()->{
                    ArrayList<Uri> removed=new ArrayList<>();
                    for(Uri u:items)if(library.delete(u)){removed.add(u);cache.remove(u);}
                    runOnUiThread(()->{
                        writing=false;if(isDestroyed())return;
                        for(Uri u:removed)deleted(u);
                        leaveSelection();refreshLibrary(false);
                        int failures=items.size()-removed.size();
                        notice(failures==0?"Deleted "+count:removed.size()+" deleted · "+failures+" could not be deleted");
                    });
                });
            });
    }
    private void more(Clip item){
        String[] options={"Edit in Studio","Rename",item.favorite?"Remove favorite":"Add to favorites","Share","Select","Delete"};
        choiceDialog(item.name,options,-1,which->{
            ArrayList<Uri> one=new ArrayList<>();one.add(item.uri);
            switch(which){
                case 0:editClip(item.uri);break;
                case 1:rename(item);break;
                case 2:favorite(item);break;
                case 3:shareVideos(one);break;
                case 4:select(item.uri);break;
                case 5:confirmDelete(one);break;
            }
        });
    }
    private void favorite(Clip c){library.favorite(c.uri,!c.favorite);refreshLibrary(false);}
    private ImageView tool(String label,int icon,Runnable action){
        ImageView btn=iconButton(label,icon,action);btn.setBackground(null);return btn;
    }
    void showClips(LinearLayout header,LinearLayout editor,List<Clip> clips){
        int order=pref.getInt("clipOrder",0);
        visible.clear();
        String needle=query.toLowerCase(Locale.ROOT);
        long bytes=0;
        for(Clip item:clips){
            if(favorites&&!item.favorite)continue;
            if(!(item.name+" "+item.mode).toLowerCase(Locale.ROOT).contains(needle))continue;
            visible.add(item);bytes+=item.size;
        }
        if(order==1)Collections.reverse(visible);
        if(order==2)visible.sort((a,b)->a.name.compareToIgnoreCase(b.name));
        if(order==3)visible.sort((a,b)->Long.compare(b.size,a.size));
        TextView heading=text(selecting?selected.size()+" selected":"Clips",selecting?23:29,fg,true);heading.setTypeface(black);grow(header,heading);
        if(!selecting)header.addView(tool("Search clips",R.drawable.ic_search,()->input("Search clips","Name or mode",query,"Search",q->{query=q;refreshLibrary(true);})),dp(44),dp(44));
        TextView select=button(selecting?"Done":"Select",0,selecting?accent:card,selecting?INK:fg,()->{
            if(selecting)leaveSelection();else selecting=true;
            refreshLibrary(false);
        });
        header.addView(select);
        if(!selecting){
            LinearLayout filters=stack(true);add(editor,filters,12);
            TextView all=button("All",0,!favorites?accent:card,!favorites?INK:fg,()->{favorites=false;refreshLibrary(true);});
            filters.addView(all);gap(filters,7);
            TextView stars=button("Favorites",R.drawable.ic_heart,favorites?accent:card,favorites?INK:fg,()->{favorites=true;refreshLibrary(true);});
            filters.addView(stars);gap(filters,7);
            TextView sort=button(ORDER[order],R.drawable.ic_arrow_down_wide_narrow,card,fg,()->choiceDialog("Sort clips",ORDER,order,i->{
                pref.edit().putInt("clipOrder",i).apply();refreshLibrary(true);
            }));
            sort.setMaxLines(1);sort.setEllipsize(TextUtils.TruncateAt.END);grow(filters,sort);
            if(!query.isEmpty())add(editor,button("Clear search   “"+query+"”",R.drawable.ic_x,card,fg,()->{query="";refreshLibrary(true);}),10);
        }
        caption(editor,visible.size()+(visible.size()==1?" clip":" clips")+"   ·   "+
            android.text.format.Formatter.formatShortFileSize(this,bytes),12);
        if(visible.isEmpty()){
            TextView empty=text(favorites?"No matching favorites":"No matching clips",17,muted,true);
            empty.setGravity(Gravity.CENTER);add(editor,empty,44);return;
        }
        for(Clip item:visible)row(editor,item);
    }
    private void row(LinearLayout list,Clip c){
        boolean checked=selected.contains(c.uri);
        LinearLayout line=stack(true);
        line.setBackground(edge(checked?Style.alpha(accent,65):card,21,checked?accent:Style.alpha(muted,22)));
        line.setPadding(dp(10),dp(10),dp(5),dp(10));
        FrameLayout thumb=new FrameLayout(this);
        thumb.setBackground(box(bg,14));thumb.setClipToOutline(true);
        thumb.addView(new Cover(c.uri),-1,-1);
        if(!selecting){
            ImageView play=image(R.drawable.ic_play,WHITE);play.setBackground(box(0x990e0b1f,15));play.setPadding(dp(5),dp(5),dp(5),dp(5));
            thumb.addView(play,new FrameLayout.LayoutParams(dp(25),dp(25),Gravity.CENTER));
        }
        line.addView(thumb,dp(78),dp(66));gap(line,11);
        LinearLayout info=stack(false);grow(line,info);
        TextView name=text(c.name,15,fg,true);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);add(info,name,0);
        String size=android.text.format.Formatter.formatShortFileSize(this,c.size);
        TextView meta=caption(info,android.text.format.DateFormat.format("MMM d, HH:mm",c.date)+"  ·  "+size,4);
        meta.setTextSize(12);
        if(c.favorite){
            ImageView star=image(R.drawable.ic_star,0xffffe374);
            star.setBackground(box(0xca26192f,11));star.setPadding(dp(3),dp(3),dp(3),dp(3));
            FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(dp(21),dp(21),Gravity.START|Gravity.TOP);
            badge.leftMargin=badge.topMargin=dp(3);thumb.addView(star,badge);
        }
        if(selecting){
            ImageView box=image(R.drawable.ic_check,INK);
            if(!checked)box.setImageDrawable(null);
            box.setPadding(dp(4),dp(4),dp(4),dp(4));
            box.setBackground(edge(checked?accent:bg,15,checked?accent:muted));gap(line,8);
            line.addView(box,dp(24),dp(24));gap(line,10);
        }else line.addView(tool("Options for "+c.name,R.drawable.ic_ellipsis,()->more(c)),dp(44),dp(48));
        line.setSelected(checked);click(line,()->{if(selecting)select(c.uri);else openClip(c);});
        line.setOnLongClickListener(v->{select(c.uri);return true;});add(list,line,10);
    }

    // Queue only covers the ScrollView actually draws. The cache is bounded in bytes.
    private final class Cover extends ImageView{
        final Uri uri;
        boolean requested;
        Cover(Uri u){
            super(ClipBrowser.this);uri=u;
            setImageResource(R.drawable.mascot);setScaleType(ScaleType.FIT_CENTER);
        }
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final RectF to=new RectF();
        @Override protected void onDraw(Canvas c){
            Bitmap known=cache.get(uri);
            if(known!=null){
                float ratio=Math.max((float)getWidth()/known.getWidth(),(float)getHeight()/known.getHeight());
                float x=(getWidth()-known.getWidth()*ratio)/2,y=(getHeight()-known.getHeight()*ratio)/2;
                to.set(x,y,getWidth()-x,getHeight()-y);c.drawBitmap(known,null,to,paint);return;
            }
            if(!requested&&!thumbs.isShutdown()){
                requested=true;
                thumbs.execute(()->{
                    if(!isAttachedToWindow())return;
                    Bitmap bm=readCover(uri);
                    if(bm!=null){cache.put(uri,bm);post(()->{requested=false;invalidate();});}
                });
            }
            super.onDraw(c);
        }

        @Override protected void onDetachedFromWindow(){requested=false;super.onDetachedFromWindow();}
    }
    private Bitmap readCover(Uri u){
        try{
            Bitmap b=getContentResolver().loadThumbnail(u,new Size(240,180),null);
            if(b!=null)return b;
        }catch(Exception ignored){}
        MediaMetadataRetriever r=new MediaMetadataRetriever();
        try{
            r.setDataSource(this,u);
            Bitmap b=r.getScaledFrameAtTime(-1,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,240,180);
            if(b==null)b=r.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST,240,180);
            return b;
        }catch(Exception ignored){return null;}
        finally{try{r.release();}catch(Exception ignored){}}
    }
    @Override protected void onDestroy(){writes.shutdown();thumbs.shutdownNow();super.onDestroy();}
}
