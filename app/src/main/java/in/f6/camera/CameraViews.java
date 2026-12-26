package in.f6.camera;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;

final class CameraViews {
    static final int PAPER=0xfff9fafb, GOLD=0xffffda44, INK=0xff050608, MUTED=0xffacafb6,
            SLATE=0xff22242a, RED=0xffff514b, GLASS=0xc0191a1e;
    static int dp(Context c,float value) {
        return Math.round(value*c.getResources().getDisplayMetrics().density);
    }
    static GradientDrawable pill(int color,float radius) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }
    static Drawable press(int color,float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x44ffffff),pill(color,radius),pill(Color.WHITE,radius));
    }
    static TextView text(Context c,String message,float size,int color) {
        TextView v=new TextView(c);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setText(message);
        v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        v.setGravity(Gravity.CENTER);
        v.setIncludeFontPadding(false);
        return v;
    }
    static final class Finder extends FrameLayout {
        private float ratio=.75f;
        Finder(Context c) { super(c);setBackgroundColor(0xff111216); }
        void aspect(float value) { ratio=value; requestLayout(); }
        @Override protected void onMeasure(int w,int h) {
            int width=MeasureSpec.getSize(w),height=MeasureSpec.getSize(h);
            if(width>height*ratio)width=Math.round(height*ratio);
            else height=Math.round(width/ratio);
            super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
        }
    }

    static final class Marks extends View {
        boolean grid;
        private float x,y;
        private long when=-10000,blink=-10000;
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Marks(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void focus(float x,float y) { this.x=x;this.y=y;when=SystemClock.uptimeMillis();invalidate(); }
        void capture(){blink=SystemClock.uptimeMillis(); invalidate();}
        @Override protected void onDraw(Canvas canvas) {
            int w=getWidth(),h=getHeight();
            float scale=getResources().getDisplayMetrics().density;
            if(grid) {
                p.setStrokeWidth(Math.max(1,scale*.55f));
                p.setColor(0x88ffffff);
                for(int i=1;i<=2;i++) {
                    canvas.drawLine(w*i/3f,0,w*i/3f,h,p);
                    canvas.drawLine(0,h*i/3f,w,h*i/3f,p);
                }
            }
            long now=SystemClock.uptimeMillis();
            if(now-when<2300) {
                float r=(28+Math.max(0,1-(now-when)/230f)*14)*scale;
                float arm=9*scale;
                p.setColor(GOLD);p.setStrokeWidth(2*scale);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setAlpha((int)Math.min(255,2300-(now-when)));
                for(int i:new int[]{-1,1})for(int j:new int[]{-1,1}) {
                    canvas.drawLine(x+i*r,y+j*r,x+i*(r-arm),y+j*r,p);
                    canvas.drawLine(x+i*r,y+j*r,x+i*r,y+j*(r-arm),p);
                }
                canvas.drawCircle(x,y,1.3f*scale,p);
                postInvalidateOnAnimation();
            }
            if(now-blink<165) {
                canvas.drawARGB((int)(120*(1-(now-blink)/165f)),255,255,255);
                postInvalidateOnAnimation();
            }
        }
    }
    static final class Shutter extends View {
        boolean movie,running;
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Shutter(Context c) {super(c);setClickable(true);setFocusable(true);}
        void render(boolean video,boolean recording,boolean enabled,boolean countdown) {
            movie=video; running=recording;
            setEnabled(enabled);
            setAlpha(enabled?1:.45f);
            setContentDescription(countdown?"Cancel timer":running?"Stop recording":movie?"Record video":"Take photo");
            invalidate();
        }
        @Override protected void drawableStateChanged(){ super.drawableStateChanged();invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            float x=getWidth()*.5f,y=getHeight()*.5f,r=Math.min(x,y)*.9f;
            p.setColor(isFocused()?GOLD:PAPER);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.075f*r);
            canvas.drawCircle(x,y,r,p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(movie?RED:PAPER);
            if(running)canvas.drawRoundRect(x-r*.4f,y-r*.4f,x+r*.4f,y+r*.4f,r*.12f,r*.12f,p);
            else canvas.drawCircle(x,y,r*(isPressed()?.68f:.82f),p);
        }
    }

    static final class Icon extends View {
        static final int LIGHT=0,TIMER=1,GRID=2,SETTINGS=3,FLIP=4,ALBUM=5,MIC=6;
        int kind;
        boolean on;
        int number;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(Context c,int kind,String description) {
            super(c); this.kind=kind;
            setContentDescription(description);
            setBackground(press(kind==FLIP||kind==ALBUM?SLATE:0,dp(c,30)));
            setClickable(true);setFocusable(true);
        }
        void set(boolean selected,int n) {
            on=selected;number=n; invalidate();
        }
        private void line(Canvas c,float a,float b,float d,float e){c.drawLine(a,b,d,e,p);}
        private void path(Canvas c,float... points) {
            Path q=new Path();q.moveTo(points[0],points[1]);
            for(int i=2;i<points.length;i+=2)q.lineTo(points[i],points[i+1]);
            c.drawPath(q,p);
        }
        @Override protected void onDraw(Canvas c) {
            c.save();
            c.translate(getWidth()/2f,getHeight()/2f);
            float f=dp(getContext(),kind==FLIP?28:23)/24f;
            c.scale(f,f);c.translate(-12,-12);
            p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeWidth(1.8f);p.setColor(on?GOLD:PAPER);
            switch(kind) {
                case LIGHT:
                    if(on) {
                        p.setStyle(Paint.Style.FILL_AND_STROKE);
                        path(c,13.7f,2,4.6f,13.1f,11,13.1f,10.1f,22,19.4f,10.6f,13,10.6f,13.7f,2);
                        if(number==Controls.FLASH_AUTO||number==Controls.TORCH){
                            p.setStyle(Paint.Style.FILL);p.setTextSize(8f);p.setTypeface(Typeface.DEFAULT_BOLD);
                            p.setTextAlign(Paint.Align.CENTER);c.drawText(number==Controls.FLASH_AUTO?"A":"T",21,8,p);
                        }
                    } else {
                        path(c,9,7.4f,13.7f,2,13,10.6f,19.4f,10.6f,16.7f,14);
                        path(c,14,17,10.1f,22,11,13.1f,4.6f,13.1f,6.4f,11);
                        line(c,3,3,21,21);
                    }
                    break;
                case TIMER:
                    c.drawCircle(12,13.5f,8.1f,p);line(c,10,2,14,2);line(c,19,6.5f,20,5.5f);
                    if(number==0)path(c,12,9,12,13.5f,15,15);
                    else {
                        p.setStyle(Paint.Style.FILL);p.setTextSize(9.5f);
                        p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextAlign(Paint.Align.CENTER);
                        c.drawText(String.valueOf(number),12,17,p);
                    }
                    break;
                case GRID:
                    c.drawRoundRect(3,3,21,21,3,3,p);
                    p.setStrokeWidth(1.3f);
                    for(int i:new int[]{9,15}) {line(c,3,i,21,i);line(c,i,3,i,21);}
                    break;
                case SETTINGS:
                    for(int i=0;i<3;i++) {
                        int y=5+i*7,x=i==1?15:8;
                        line(c,3,y,x-2.25f,y);line(c,x+2.25f,y,21,y);
                        c.drawCircle(x,y,2.25f,p);
                    }
                    break;
                case FLIP:
                    c.drawArc(3,3,21,21,198,136,false,p);
                    c.drawArc(3,3,21,21,18,136,false,p);
                    path(c,20.3f,3.2f,20.3f,8.3f,15.3f,8.3f);
                    path(c,3.7f,20.8f,3.7f,15.7f,8.7f,15.7f);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(12,12,2.4f,p);
                    break;
                case ALBUM:
                    c.drawRoundRect(2.5f,3,21.5f,21,3,3,p);
                    c.drawCircle(8,9,1.6f,p);
                    path(c,3,18,9,13,12,16,16,12.4f,21,17.5f);break;
                case MIC:
                    c.drawRoundRect(9,2,15,14,3,3,p);
                    c.drawArc(5,4,19,18,0,180,false,p);line(c,12,18,12,22);line(c,9,22,15,22);
                    if(!on)line(c,3,3,21,21);
            }
            c.restore();
        }
    }
}
