package in.f6.camera;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import static android.view.View.*;
import static android.view.ViewGroup.LayoutParams.*;
import static in.f6.camera.Optics.*;
import static in.f6.camera.CameraViews.*;

/** The manual status strip lives beneath the finder. Its slider overlays the finder. */
final class ProPanel {
    static final int ISO=0, SHUTTER=1, FOCUS=2, WHITE=3, EV=4;
    private static final String[] NAMES={"ISO","SHUTTER","FOCUS","WB","EV"};
    final LinearLayout row,slider;
    private final TextView[] buttons=new TextView[5],values=new TextView[5];
    private final TextView reset,current;
    private final SeekBar range;
    private final Runnable changed;
    private final View zoom;
    private final Context context;
    private Lens lens;
    private Controls controls;
    private int choice=-1, iso;
    private long speed;
    private boolean pro,video;
    private long maxSpeed(){return video?Math.min(lens.speedMax,1000000000L/controls.rate()):lens.speedMax;}
    private int d(float n){return dp(context,n);}
    private final Runnable hideLater=this::hide;

    ProPanel(Context c,View zoomBar,Runnable callback) {
        context=c;changed=callback;zoom=zoomBar;
        row=new LinearLayout(c);row.setGravity(Gravity.CENTER);
        row.setPadding(d(7),0,d(7),0);
        row.setVisibility(GONE);
        for(int i=0;i<5;i++) {
            final int key=i;
            LinearLayout group=new LinearLayout(c);
            group.setGravity(Gravity.CENTER);group.setOrientation(LinearLayout.VERTICAL);
            TextView label=text(c,NAMES[i],10,MUTED);
            label.setLetterSpacing(.04f);
            TextView v=text(c,"Auto",13,PAPER);
            v.setSingleLine(true);v.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,2);
            group.addView(label,MATCH_PARENT,d(17));group.addView(v,MATCH_PARENT,d(23));
            group.setOnClickListener(b->{if(choice==key)hide();else show(key);});
            group.setFocusable(true);
            row.addView(group,new LinearLayout.LayoutParams(0,d(50),1));
            buttons[i]=label;values[i]=v;
        }
        slider=new LinearLayout(c);slider.setGravity(Gravity.CENTER);
        slider.setBackground(pill(0xdf16171b,d(26)));slider.setPadding(d(4),0,d(6),0);
        slider.setVisibility(GONE);slider.setClickable(true);
        reset=text(c,"Auto",13,GOLD);reset.setBackground(press(0,d(24)));
        reset.setOnClickListener(v->resetSelection());
        slider.addView(reset,d(55),d(45));
        range=new SeekBar(c);range.setProgressTintList(ColorStateList.valueOf(GOLD));
        range.setThumbTintList(ColorStateList.valueOf(GOLD));
        range.setProgressBackgroundTintList(ColorStateList.valueOf(0x99ffffff));
        slider.addView(range,new LinearLayout.LayoutParams(0,d(44),1));
        current=text(c,"",13,PAPER);
        current.setSingleLine();current.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,2);
        current.setBackground(press(0,d(22)));current.setOnClickListener(v->hide());
        slider.addView(current,d(74),d(45));
        range.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b,int p,boolean user) {
                if(!user||choice<0||lens==null)return;
                if(choice==ISO||choice==SHUTTER)
                    controls.useManual(iso,speed,lens.isoMin,lens.isoMax,lens.speedMin,maxSpeed());
                switch(choice) {
                    case ISO: controls.iso=(int)logValue(p,lens.isoMin,lens.isoMax);break;
                    case SHUTTER: controls.exposure=logValue(p,lens.speedMin,maxSpeed());break;
                    case FOCUS: controls.af=Controls.AF_OFF;controls.focus=lens.focusMax*p/1000f;break;
                    case WHITE: if(p<lens.white.size())controls.setWB(p,0); else controls.setWB(0,2000+(p-lens.white.size())*100);break;
                    case EV: controls.aeLock=false;controls.ev=lens.evMin+p;break;
                }
                changed.run(); refresh();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {slider.removeCallbacks(hideLater);}
            @Override public void onStopTrackingTouch(SeekBar b) {autoHide();}
        });
    }

    void attach(Lens lens,Controls controls,boolean manualMode,boolean movie) {
        video=movie;
        hide();
        this.lens=lens;this.controls=controls;this.pro=manualMode;
        iso=0;speed=0;
        row.setVisibility(pro?VISIBLE:GONE);refresh();
    }
    void reading(int iso,long speed) {this.iso=iso;this.speed=speed;}
    private boolean supported(int key) {
        switch(key) {
            case ISO: case SHUTTER:return lens.manual;
            case FOCUS:return lens.focusMax>0;
            case WHITE:return lens.features.manualWhite||lens.white.size()>1;
            default:return !controls.manual()&&lens.evMin<lens.evMax&&lens.evStep>0;
        }
    }
    private String value(int key) {
        if(!supported(key))return "—";
        switch(key) {
            case ISO:return controls.manual()?Integer.toString(controls.iso):"Auto";
            case SHUTTER:return seconds(controls.exposure);
            case FOCUS:return controls.focus<0?(controls.af==Controls.AF_MACRO?"Macro":"Auto"):controls.focus<0.01f?"∞":
                    Math.round(controls.focus*100/lens.focusMax)+"%";
            case WHITE:return controls.kelvin>0?controls.kelvin+" K":Lens.whiteName(lens.white.get(controls.wb));
            default:return ev(controls.ev*lens.evStep);
        }
    }
    void refresh() {
        if(lens==null)return;
        for(int i=0;i<5;i++) {
            View group=row.getChildAt(i);
            boolean available=supported(i);
            group.setEnabled(available);group.setAlpha(available?1f:.46f);
            group.setBackground(press(i==choice?SLATE:0,d(13)));
            group.setContentDescription(NAMES[i]+" "+value(i));
            buttons[i].setTextColor(i==choice?GOLD:MUTED);
            values[i].setText(value(i));
            values[i].setTextColor(i==choice?GOLD:PAPER);
        }
        if(choice>=0) {
            current.setText((choice==EV?"EV ":"")+value(choice));
            range.setContentDescription(NAMES[choice]+", "+value(choice));
        }
    }
    void hide() {
        slider.removeCallbacks(hideLater);
        choice=-1;
        slider.setVisibility(GONE);
        zoom.setVisibility(VISIBLE);
        refresh();
    }
    boolean visible() {return choice>=0;}
    void show(int key) {
        if(lens==null||!supported(key))return;
        choice=key;
        int max=1000,position=0;
        switch(key) {
            case ISO:position=position(controls.manual()?controls.iso:(iso>0?iso:100),lens.isoMin,lens.isoMax);break;
            case SHUTTER:position=position(controls.manual()?controls.exposure:(speed>0?speed:10000000L),
                    lens.speedMin,maxSpeed());break;
            case FOCUS:position=Math.round(Math.max(0f,controls.focus)*1000/lens.focusMax);break;
            case WHITE:max=lens.white.size()-1+(lens.features.manualWhite?81:0);position=controls.kelvin>0?lens.white.size()+(controls.kelvin-2000)/100:controls.wb;break;
            case EV:max=lens.evMax-lens.evMin;position=controls.ev-lens.evMin;break;
        }
        range.setMax(max);
        range.setProgress(position);
        reset.setText(key==EV?"Zero":"Auto");
        reset.setContentDescription(key==EV?"Reset exposure":key==ISO||key==SHUTTER?
                "Return ISO and shutter to auto":"Reset "+NAMES[key]);
        zoom.setVisibility(GONE);slider.setVisibility(VISIBLE);
        refresh();autoHide();
    }
    private void autoHide() {
        slider.removeCallbacks(hideLater);
        if(!pro)slider.postDelayed(hideLater,4200);
    }
    private void resetSelection() {
        switch(choice) {
            case ISO:case SHUTTER:controls.autoExposure();break;
            case WHITE:controls.setWB(0,0);break;
            case FOCUS:controls.af=Controls.AF_DEFAULT;controls.focus=-1;break;
            case EV:controls.ev=0;break;
        }
        changed.run(); show(choice);
    }
}
