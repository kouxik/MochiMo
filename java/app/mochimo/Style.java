package app.mochimo;

import android.app.Activity;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;

abstract class Style extends Activity {
    static final int INK=0xff13121d, WHITE=0xfffffbf5;
    static final String[] names={"Midnight","Matcha","Blueberry","Black cherry"};
    static final int[][] colors={
        {INK,0xff291b36,0xff8d7dfb,0xfff77a9b,0xfff9b4c6,0xfff7df7e},
        {0xff0e1b1d,0xff193232,0xff80dbb8,0xffffaf98,0xffbfddce,0xfff9da88},
        {0xff101729,0xff1c2946,0xff81baff,0xffc19cff,0xffbbcef4,0xffffdb83},
        {0xff1f111a,0xff3a1c2b,0xffff86a7,0xffffbf80,0xffffc2ce,0xffffe293}
    };
    static final int[][] daylight={
        {0xfff7f3ff,0xffffffff,0xffab99ff,0xffbc3567,0xff705775,0xffa0610c},
        {0xffedf8f3,0xffffffff,0xff8ae0bf,0xffa3473d,0xff426459,0xff885a0f},
        {0xffeef5ff,0xffffffff,0xff90c5ff,0xff794ebd,0xff485979,0xff9d5807},
        {0xfffff0f4,0xffffffff,0xffffa1bd,0xffb03a53,0xff764955,0xffa05112}
    };
    boolean light;
    int appearance,fg;
    int[][] palettes(){return light?daylight:colors;}
    android.app.AlertDialog.Builder dialog(){
        return new android.app.AlertDialog.Builder(this,light?android.R.style.Theme_Material_Light_Dialog_Alert:android.R.style.Theme_Material_Dialog_Alert);
    }
    static final int[] accents={0xff8d7dfb,0xfff77a9b,0xfff7df7e,0xff86e1bb,0xff80c7ff};
    int bg,card,accent,rose,muted,butter,theme,custom;
    SharedPreferences pref;
    Typeface regular,bold,black;
    void palette(){
        pref=getSharedPreferences("studio",0);
        theme=pref.getInt("theme",0);custom=pref.getInt("accent",-1);
        appearance=pref.getInt("appearance",0);
        light=appearance==1||(appearance==2&&(getResources().getConfiguration().uiMode&48)==16);
        fg=light?0xff281d3b:WHITE;
        View decor=getWindow().getDecorView();
        int flags=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility((decor.getSystemUiVisibility()&~flags)|(light?flags:0));
        getWindow().setBackgroundDrawable(new ColorDrawable(palettes()[theme][0]));
        int[] p=palettes()[theme];
        bg=p[0];card=p[1];accent=custom<0?p[2]:accents[custom];rose=p[3];muted=p[4];butter=p[5];
        if(regular==null){
            regular=getResources().getFont(R.font.nunito_body);bold=getResources().getFont(R.font.nunito_bold);black=getResources().getFont(R.font.nunito_brand);
        }
    }
    int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    static int alpha(int c,int a){return c&0xffffff|a<<24;}
    GradientDrawable box(int color,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(r));return d;
    }
    GradientDrawable edge(int color,int r,int border){
        GradientDrawable d=box(color,r);d.setStroke(Math.max(1,dp(1)),border);return d;
    }
    void click(View v,Runnable action){
        v.setFocusable(true);v.setClickable(true);v.setOnClickListener(x->action.run());
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(light?0x1e291b36:0x3cffffff),null,box(WHITE,20)));
    }
    TextView text(String s,int size,int color,boolean strong){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setTypeface(strong?bold:regular);t.setIncludeFontPadding(false);return t;
    }
    TextView brand(int size){
        TextView title=text("",size,fg,true);title.setTypeface(black);title.setLetterSpacing(-.04f);
        SpannableString word=new SpannableString("MochiMo");
        word.setSpan(new ForegroundColorSpan(rose),5,7,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(word);return title;
    }
    ImageView image(int id,int color){
        ImageView i=new ImageView(this);i.setImageResource(id);
        if(color!=0)i.setColorFilter(color);return i;
    }
    TextView button(String title,int icon,int fill,int color,Runnable onTap){
        TextView b=text(title,14,color,true);b.setGravity(Gravity.CENTER);b.setMinHeight(dp(48));
        b.setPadding(dp(12),dp(7),dp(12),dp(7));
        if(icon!=0){
            Drawable d=getDrawable(icon).mutate();d.setTint(color);d.setBounds(0,0,dp(19),dp(19));
            b.setCompoundDrawables(d,null,null,null);b.setCompoundDrawablePadding(dp(7));
        }
        b.setBackground(box(fill,18));click(b,onTap);return b;
    }
    ImageView iconButton(String label,int icon,Runnable action){
        ImageView v=image(icon,fg);v.setContentDescription(label);v.setPadding(dp(11),dp(11),dp(11),dp(11));
        v.setBackground(box(card,24));click(v,action);return v;
    }
    LinearLayout stack(boolean row){
        LinearLayout l=new LinearLayout(this);l.setOrientation(row?0:1);l.setGravity(row?Gravity.CENTER_VERTICAL:Gravity.TOP);return l;
    }
    void add(LinearLayout l,View v,int margin){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.topMargin=dp(margin);l.addView(v,p);
    }
    void grow(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    void gap(LinearLayout l,int w){l.addView(new Space(this),dp(w),1);}
    LinearLayout panel(LinearLayout l,int space){
        LinearLayout v=stack(false);v.setBackground(box(card,24));
        v.setPadding(dp(16),dp(16),dp(16),dp(16));add(l,v,space);return v;
    }
    void heading(LinearLayout l,String title,int icon,int color){
        LinearLayout h=stack(true);h.addView(image(icon,color),dp(23),dp(23));gap(h,10);
        grow(h,text(title,18,fg,true));add(l,h,0);
    }
    TextView caption(LinearLayout l,String title,int top){
        TextView t=text(title,13,muted,false);t.setLineSpacing(dp(2),1f);add(l,t,top);return t;
    }
    void openUrl(String url){
        try{
            Intent i=new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        }catch(Exception e){
            Toast.makeText(this,"Could not open link",Toast.LENGTH_SHORT).show();
        }
    }
    LinearLayout coffeePill(Runnable onTap){
        LinearLayout pill=stack(true);
        pill.setBackground(edge(card,24,alpha(muted,46)));
        pill.setPadding(dp(5),dp(5),dp(13),dp(5));
        pill.setMinimumHeight(dp(40));
        FrameLayout badge=new FrameLayout(this);
        badge.setBackground(box(0xffffdd00,15));
        badge.addView(image(R.drawable.ic_bmc_cup,0),new FrameLayout.LayoutParams(dp(19),dp(19),Gravity.CENTER));
        pill.addView(badge,dp(30),dp(30));
        gap(pill,7);
        TextView label=text("Support",14,fg,true);
        pill.addView(label);
        click(pill,onTap);
        return pill;
    }
    android.app.AlertDialog showSheet(View content){
        return showSheet(content,alpha(muted,44));
    }
    android.app.AlertDialog showSheet(View content,int borderColor){
        FrameLayout cardWrap=new FrameLayout(this);
        cardWrap.setBackground(edge(card,28,borderColor));
        cardWrap.setElevation(dp(12));
        cardWrap.addView(content,new FrameLayout.LayoutParams(-1,-2));
        FrameLayout outer=new FrameLayout(this);
        outer.setPadding(dp(18),dp(18),dp(18),dp(18));
        outer.addView(cardWrap,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        android.app.AlertDialog dlg=new android.app.AlertDialog.Builder(this).setView(outer).create();
        Window w=dlg.getWindow();
        if(w!=null){
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(light?0.36f:0.62f);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
        return dlg;
    }
    private LinearLayout modalColumn(int icon,int iconColor,String headingText,String bodyText){
        LinearLayout col=stack(false);
        col.setPadding(dp(22),dp(22),dp(22),dp(20));
        LinearLayout top=stack(true);
        if(icon!=0){
            FrameLayout badge=new FrameLayout(this);
            badge.setBackground(box(alpha(iconColor,34),22));
            badge.addView(image(icon,iconColor),new FrameLayout.LayoutParams(dp(21),dp(21),Gravity.CENTER));
            top.addView(badge,dp(42),dp(42));
            gap(top,12);
        }
        TextView title=text(headingText,19,fg,true);title.setTypeface(black);
        title.setLineSpacing(dp(2),1f);
        grow(top,title);
        add(col,top,0);
        if(bodyText!=null&&!bodyText.isEmpty()){
            TextView msg=text(bodyText,14,muted,false);
            msg.setLineSpacing(dp(3),1f);
            add(col,msg,12);
        }
        return col;
    }
    android.app.AlertDialog confirmDialog(int icon,int iconColor,String title,String message,String negative,String positive,boolean destructive,Runnable onConfirm){
        LinearLayout col=modalColumn(icon,iconColor,title,message);
        final android.app.AlertDialog[] holder=new android.app.AlertDialog[1];
        LinearLayout actions=stack(true);add(col,actions,20);
        TextView neg=button(negative,0,bg,fg,()->{if(holder[0]!=null)holder[0].dismiss();});
        grow(actions,neg);
        gap(actions,10);
        int fill=destructive?rose:accent;
        TextView pos=button(positive,0,fill,INK,()->{
            if(holder[0]!=null)holder[0].dismiss();
            if(onConfirm!=null)onConfirm.run();
        });
        grow(actions,pos);
        holder[0]=showSheet(col,destructive?alpha(rose,65):alpha(muted,44));
        return holder[0];
    }
    android.app.AlertDialog infoDialog(int icon,int iconColor,String title,String message,String buttonLabel){
        LinearLayout col=modalColumn(icon,iconColor,title,null);
        if(message!=null&&!message.isEmpty()){
            ScrollView sv=new ScrollView(this);sv.setVerticalScrollBarEnabled(false);
            TextView msg=text(message,14,muted,false);msg.setLineSpacing(dp(4),1f);
            sv.addView(msg,-1,-2);
            LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);
            sp.topMargin=dp(12);col.addView(sv,sp);
        }
        final android.app.AlertDialog[] holder=new android.app.AlertDialog[1];
        add(col,button(buttonLabel,0,accent,INK,()->{if(holder[0]!=null)holder[0].dismiss();}),20);
        holder[0]=showSheet(col);
        return holder[0];
    }
    android.app.AlertDialog choiceDialog(String title,String[] options,int checked,java.util.function.IntConsumer onPick){
        LinearLayout col=stack(false);
        col.setPadding(dp(18),dp(20),dp(18),dp(16));
        TextView head=text(title,18,fg,true);head.setTypeface(black);
        head.setPadding(dp(4),0,dp(4),dp(6));
        head.setMaxLines(2);head.setEllipsize(TextUtils.TruncateAt.END);
        add(col,head,0);
        final android.app.AlertDialog[] holder=new android.app.AlertDialog[1];
        for(int i=0;i<options.length;i++){
            final int idx=i;
            boolean sel=i==checked;
            boolean danger=options[i].equalsIgnoreCase("Delete");
            LinearLayout row=stack(true);
            row.setPadding(dp(14),dp(13),dp(14),dp(13));
            row.setMinimumHeight(dp(48));
            row.setBackground(sel?edge(alpha(accent,38),16,accent):box(bg,16));
            TextView label=text(options[i],15,danger?rose:fg,true);
            grow(row,label);
            if(sel)row.addView(image(R.drawable.ic_check,accent),dp(19),dp(19));
            click(row,()->{if(holder[0]!=null)holder[0].dismiss();onPick.accept(idx);});
            add(col,row,8);
        }
        add(col,button("Cancel",0,bg,muted,()->{if(holder[0]!=null)holder[0].dismiss();}),12);
        ScrollView sv=new ScrollView(this);sv.setVerticalScrollBarEnabled(false);sv.addView(col,-1,-2);
        holder[0]=showSheet(sv);
        return holder[0];
    }
    android.app.AlertDialog inputDialog(String title,String hint,String original,String positiveLabel,boolean validateName,java.util.function.Consumer<String> accept){
        LinearLayout col=stack(false);
        col.setPadding(dp(22),dp(22),dp(22),dp(20));
        TextView head=text(title,19,fg,true);head.setTypeface(black);
        add(col,head,0);
        EditText field=new EditText(this);
        field.setTextColor(fg);field.setHintTextColor(muted);field.setTypeface(regular);
        field.setTextSize(15);field.setSingleLine(true);
        field.setText(original);field.setHint(hint);field.setSelectAllOnFocus(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(68)});
        field.setPadding(dp(14),dp(12),dp(14),dp(12));
        field.setBackground(edge(bg,16,alpha(accent,110)));
        add(col,field,14);
        TextView err=text("",12,rose,true);err.setVisibility(View.GONE);
        add(col,err,6);
        final android.app.AlertDialog[] holder=new android.app.AlertDialog[1];
        Runnable submit=()->{
            String s=field.getText().toString().trim();
            if(validateName&&Library.cleanName(s).isEmpty()){
                err.setText("Use 1–64 characters without file path symbols.");
                err.setVisibility(View.VISIBLE);
                field.setBackground(edge(bg,16,rose));
                return;
            }
            if(holder[0]!=null)holder[0].dismiss();
            accept.accept(s);
        };
        LinearLayout actions=stack(true);add(col,actions,18);
        grow(actions,button("Cancel",0,bg,fg,()->{if(holder[0]!=null)holder[0].dismiss();}));
        gap(actions,10);
        grow(actions,button(positiveLabel,0,accent,INK,submit));
        field.setOnEditorActionListener((t,i,e)->{submit.run();return true;});
        holder[0]=showSheet(col);
        Window w=holder[0].getWindow();
        if(w!=null)w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        field.post(field::requestFocus);
        return holder[0];
    }
    android.app.AlertDialog updateDialog(UpdateChecker.Release rel,String currentVersion,Runnable onSkip){
        LinearLayout col=stack(false);
        col.setPadding(dp(22),dp(22),dp(22),dp(20));
        LinearLayout top=stack(true);
        FrameLayout badge=new FrameLayout(this);
        badge.setBackground(box(alpha(accent,42),24));
        badge.addView(image(R.drawable.ic_sparkles,accent),new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        top.addView(badge,dp(48),dp(48));gap(top,12);
        LinearLayout titles=stack(false);
        TextView head=text("Update available",20,fg,true);head.setTypeface(black);
        add(titles,head,0);
        LinearLayout pillRow=stack(true);
        TextView verPill=text("v"+currentVersion+"  →  v"+rel.version,12,INK,true);
        verPill.setPadding(dp(9),dp(3),dp(9),dp(3));
        verPill.setBackground(box(accent,10));
        pillRow.addView(verPill);
        add(titles,pillRow,5);
        grow(top,titles);
        add(col,top,0);
        if(!rel.title.isEmpty()&&!rel.title.equalsIgnoreCase(rel.tag)){
            TextView sub=text(rel.title,15,fg,true);
            add(col,sub,14);
        }
        if(!rel.notes.isEmpty()){
            ScrollView notesScroll=new ScrollView(this){
                @Override protected void onMeasure(int ws,int hs){
                    int maxH=dp(170);
                    int mode=MeasureSpec.getMode(hs);
                    int size=MeasureSpec.getSize(hs);
                    int cap=mode==MeasureSpec.UNSPECIFIED?maxH:Math.min(size,maxH);
                    super.onMeasure(ws,MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST));
                }
            };
            notesScroll.setVerticalScrollBarEnabled(false);
            notesScroll.setBackground(box(bg,16));
            notesScroll.setPadding(dp(14),dp(12),dp(14),dp(12));
            TextView notes=text(rel.notes,13,muted,false);
            notes.setLineSpacing(dp(3),1f);
            notesScroll.addView(notes,-1,-2);
            add(col,notesScroll,12);
        }
        final android.app.AlertDialog[] holder=new android.app.AlertDialog[1];
        LinearLayout actions=stack(true);add(col,actions,18);
        grow(actions,button("Later",0,bg,fg,()->{if(holder[0]!=null)holder[0].dismiss();}));
        gap(actions,10);
        grow(actions,button("Download",R.drawable.ic_download,accent,INK,()->{
            if(holder[0]!=null)holder[0].dismiss();
            openUrl(rel.downloadUrl);
        }));
        TextView skip=text("Skip v"+rel.version,13,muted,true);
        skip.setGravity(Gravity.CENTER);skip.setMinHeight(dp(38));
        click(skip,()->{
            if(holder[0]!=null)holder[0].dismiss();
            if(onSkip!=null)onSkip.run();
        });
        add(col,skip,8);
        holder[0]=showSheet(col,alpha(accent,110));
        return holder[0];
    }
}
