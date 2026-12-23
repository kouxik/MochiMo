package app.mochimo;

import android.animation.ValueAnimator;
import android.view.*;
import android.widget.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import java.util.ArrayList;

final class Intro extends FrameLayout {
    private final ValueAnimator clock=ValueAnimator.ofFloat(0,1);
    Intro(Style a){
        super(a);setClickable(true);setBackgroundColor(a.bg);
        LinearLayout group=a.stack(false);group.setGravity(Gravity.CENTER);
        addView(group,new LayoutParams(-1,-2,Gravity.CENTER));
        FrameLayout sky=new FrameLayout(a);
        group.addView(sky,a.dp(254),a.dp(184));
        GradientDrawable glow=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{Style.alpha(a.accent,104),Style.alpha(a.accent,0)});
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);glow.setGradientRadius(a.dp(102));sky.setBackground(glow);
        ImageView cat=a.image(R.drawable.mascot,0);
        sky.addView(cat,new LayoutParams(a.dp(145),a.dp(127),Gravity.CENTER));
        ArrayList<View> stars=new ArrayList<>();
        int[][] points={{38,43,19},{174,15,22},{207,107,15},{56,134,13},{23,95,11},{218,56,10}};
        for(int[] pt:points){
            ImageView star=a.image(R.drawable.ic_sparkle,stars.size()%2==0?a.rose:a.butter);
            LayoutParams p=new LayoutParams(a.dp(pt[2]),a.dp(pt[2]));
            p.leftMargin=a.dp(pt[0]);p.topMargin=a.dp(pt[1]);sky.addView(star,p);stars.add(star);
        }
        TextView word=a.brand(37);word.setGravity(Gravity.CENTER);group.addView(word);
        clock.setInterpolator(new android.view.animation.LinearInterpolator());
        clock.setDuration(1360);
        clock.addUpdateListener(anim->{
            float t=(float)anim.getAnimatedValue();
            float hop=(float)Math.sin(Math.PI*Math.min(1,t*1.7));
            float squash=(float)Math.exp(-Math.pow((t-.6)*18,2));
            cat.setTranslationY(-a.dp(20)*hop);
            cat.setRotation((float)Math.sin(t*11)*8*(1-t));
            cat.setScaleX(1+.1f*squash);cat.setScaleY(1-.12f*squash);
            for(int i=0;i<stars.size();i++){
                View v=stars.get(i);
                float s=(float)Math.max(0, Math.sin((t-i*.036)*Math.PI*1.2));
                v.setAlpha(s);v.setScaleX(s);v.setScaleY(s);v.setRotation(85*t);
            }
            word.setAlpha(Math.min(1,t*5));word.setTranslationY((1-word.getAlpha())*a.dp(14));
            setAlpha(Math.min(1,(1-t)*6));
            if(t>=1)dismiss();
        });
        setOnClickListener(v->dismiss());
    }
    void dismiss(){clock.cancel();if(getParent() instanceof ViewGroup)((ViewGroup)getParent()).removeView(this);}
    protected void onAttachedToWindow(){super.onAttachedToWindow();clock.start();}
    protected void onDetachedFromWindow(){clock.cancel();super.onDetachedFromWindow();}
}
