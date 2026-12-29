package com.wangshaojie.libretv;
import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.widget.*;

/**
 * 全局设计系统 ——「静观 TV · 暗夜影院版」（参考 BT 电视端大屏风格）。
 *
 * 视觉原则：
 *   1. 纯净深炭黑画布 (#121417) + 极窄沉静侧栏 (#0D0F12) + 柔和圆角深灰卡片 (#1C2026)，
 *      电视大屏暗室观影柔和护眼。
 *   2. 柔和翡翠绿 (#4E9F65) 作为克制强调色，只在主操作、聚焦亮框、激活态出现。
 *   3. 遥控器焦点一眼可见：卡片聚焦呈「2.5dp 亮翠绿描边 + 微亮底 + 1.04x 平滑放大」，
 *      侧栏与按钮聚焦呈翡翠绿实心或亮边高对比态。
 */
final class Ui {
    static final int
        BG           = Color.rgb(18, 20, 23),    // #121417 主画布
        NAV_BG       = Color.rgb(13, 15, 18),    // #0D0F12 极窄侧边栏
        SURFACE      = Color.rgb(26, 30, 36),    // #1A1E24 面板 / 弹窗
        CARD         = Color.rgb(31, 36, 43),    // #1F242B 常态卡片
        CARD_FOCUSED = Color.rgb(42, 49, 58),    // #2A313A 聚焦卡片
        CHIP         = Color.rgb(38, 43, 52),    // #262B34 胶囊 / 标签底
        LINE         = Color.rgb(50, 57, 68),    // #323944 细腻分割线
        TEXT         = Color.rgb(242, 244, 248), // #F2F4F8 主文字
        MUTED        = Color.rgb(152, 160, 173), // #98A0AD 次要文字
        FAINT        = Color.rgb(98, 106, 120),  // #626A78 辅助提示
        ACCENT       = Color.rgb(78, 159, 101),  // #4E9F65 翡翠绿强调色
        ACCENT_LIGHT = Color.rgb(118, 206, 142), // #76CE8E 亮翠绿焦点描边
        ACCENT_DEEP  = Color.rgb(56, 122, 75),   // #387A4B 深翠绿
        ACCENT_SOFT  = Color.rgb(31, 52, 39),    // #1F3427 柔和绿选中底
        ON_ACCENT    = Color.rgb(255, 255, 255), // 纯白字
        RATING       = Color.rgb(245, 186, 86),  // #F5BA56 暖金评分
        WARN         = Color.rgb(236, 172, 76),
        BAD          = Color.rgb(232, 108, 108), // #E86C6C 柔和告警红
        DARK         = Color.rgb(12, 14, 17),
        DARK_CARD    = Color.rgb(24, 28, 34);

    private static volatile String cachedUiMode;

    static int dp(Context c,int n){return Math.round(c.getResources().getDisplayMetrics().density*n);}

    /** 读取界面模式偏好：auto（自动检测）/ tv（强制 TV 大屏）/ phone（强制手机） */
    static String uiMode(Context c){
        String m=cachedUiMode;
        if(m==null){
            m=c.getApplicationContext().getSharedPreferences("libretv",Context.MODE_PRIVATE).getString("ui-mode","auto");
            cachedUiMode=m;
        }
        return m;
    }

    static void setUiMode(Context c,String mode){
        String normalized=("tv".equals(mode)||"phone".equals(mode))?mode:"auto";
        cachedUiMode=normalized;
        c.getApplicationContext().getSharedPreferences("libretv",Context.MODE_PRIVATE)
                .edit().putString("ui-mode",normalized).apply();
    }

    static boolean isSystemTv(Context c){
        UiModeManager mgr=(UiModeManager)c.getSystemService(Context.UI_MODE_SERVICE);
        return mgr!=null&&mgr.getCurrentModeType()==Configuration.UI_MODE_TYPE_TELEVISION;
    }

    static boolean resolveTv(String mode,boolean systemTv){
        if("tv".equals(mode))return true;
        if("phone".equals(mode))return false;
        return systemTv;
    }

    static boolean tv(Context c){return resolveTv(uiMode(c),isSystemTv(c));}

    /** 圆角色块（默认 10dp 圆角；stroke != 0 时画 1dp 细描边）。 */
    static GradientDrawable shape(int color,int stroke){return shape(color,stroke,10);}
    static GradientDrawable shape(int color,int stroke,int radiusDp){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        if(radiusDp>0)d.setCornerRadius(radiusDp*2f);
        if(stroke!=0)d.setStroke(2,stroke);
        return d;
    }
    /** 像素级精确圆角与描边（需要 Context 换算 dp）。 */
    static GradientDrawable rounded(Context c,int color,int strokeColor,int strokeDp,int radiusDp){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        if(radiusDp>0)d.setCornerRadius(dp(c,radiusDp));
        if(strokeColor!=0&&strokeDp>0)d.setStroke(dp(c,strokeDp),strokeColor);
        return d;
    }

    /** 海报圆角裁剪（API 21+ 原生 ViewOutlineProvider）。 */
    static void clipRound(final View v,final int radiusDp){
        if(Build.VERSION.SDK_INT<21)return;
        if(radiusDp<=0){v.setClipToOutline(false);return;}
        final float r=dp(v.getContext(),radiusDp);
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider(){
            public void getOutline(View view,android.graphics.Outline outline){
                outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),r);
            }
        });
    }

    static void elevate(View v,float amount){}

    static GradientDrawable fade(Context c,GradientDrawable.Orientation o,int from,int to){
        GradientDrawable d=new GradientDrawable(o,new int[]{from,to});
        return d;
    }

    static GradientDrawable pill(Context c,int color){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c,999));
        return d;
    }

    static GradientDrawable circle(int color){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);
        d.setShape(GradientDrawable.OVAL);
        return d;
    }

    /** 播放页的深色浮层面板：高不透明度深灰 + 精致圆角 + 微弱描边。 */
    static GradientDrawable glass(int fill,int stroke,int radiusDp){
        GradientDrawable d=new GradientDrawable();
        d.setColor(0xE6000000|(fill&0x00FFFFFF));
        if(radiusDp>0)d.setCornerRadius(radiusDp*1.5f);
        if(stroke!=0)d.setStroke(1,stroke);
        return d;
    }

    static final class TrackDrawable extends android.graphics.drawable.Drawable{
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int color;private final float heightPx;
        TrackDrawable(int color,float heightPx){this.color=color;this.heightPx=heightPx;}
        @Override public void draw(android.graphics.Canvas canvas){
            android.graphics.Rect b=getBounds();
            if(b.width()<=0||b.height()<=0)return;
            float cy=(b.top+b.bottom)/2f,h=heightPx/2f;
            paint.setShader(null);paint.setColor(color);
            canvas.drawRoundRect(b.left,cy-h,b.right,cy+h,h,h,paint);
        }
        @Override protected void onBoundsChange(android.graphics.Rect b){}
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(android.graphics.ColorFilter colorFilter){paint.setColorFilter(colorFilter);}
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }

    static final class BarDrawable extends android.graphics.drawable.Drawable{
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int startColor,endColor;private final float heightPx;
        BarDrawable(int startColor,int endColor,float heightPx){this.startColor=startColor;this.endColor=endColor;this.heightPx=heightPx;}
        @Override public void draw(android.graphics.Canvas canvas){
            android.graphics.Rect b=getBounds();
            if(b.width()<=0||b.height()<=0)return;
            float cy=(b.top+b.bottom)/2f,h=heightPx/2f;
            paint.setShader(null);paint.setColor(ACCENT);
            canvas.drawRoundRect(b.left,cy-h,b.right,cy+h,h,h,paint);
        }
        @Override protected void onBoundsChange(android.graphics.Rect b){}
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(android.graphics.ColorFilter colorFilter){paint.setColorFilter(colorFilter);}
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }

    static android.graphics.drawable.Drawable progressBar(int trackColor,int startColor,int endColor,int heightPx){
        android.graphics.drawable.ClipDrawable clip=new android.graphics.drawable.ClipDrawable(new BarDrawable(startColor,endColor,heightPx),android.view.Gravity.START,android.graphics.drawable.ClipDrawable.HORIZONTAL);
        LayerDrawable l=new LayerDrawable(new android.graphics.drawable.Drawable[]{new TrackDrawable(trackColor,heightPx),clip});
        l.setId(0,android.R.id.background);l.setId(1,android.R.id.progress);
        return l;
    }

    public static final class RingDrawable extends android.graphics.drawable.Drawable{
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int color;private final float strokePx;
        RingDrawable(int color,float strokePx){this.color=color;this.strokePx=strokePx;}
        @Override public void draw(android.graphics.Canvas canvas){
            android.graphics.Rect b=getBounds();
            if(b.width()<=0||b.height()<=0)return;
            float r=Math.min(b.width(),b.height())/2f-strokePx/2f;
            if(r<=0)return;
            float cx=b.exactCenterX(),cy=b.exactCenterY();
            paint.setShader(null);paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(strokePx);paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            for(int i=0;i<4;i++){
                paint.setColor(ACCENT_LIGHT);
                paint.setAlpha((int)(255*(1.0-i*0.22)));
                canvas.drawArc(cx-r,cy-r,cx+r,cy+r,i*90f+18f,56f,false,paint);
            }
        }
        @Override protected void onBoundsChange(android.graphics.Rect b){}
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(android.graphics.ColorFilter colorFilter){paint.setColorFilter(colorFilter);}
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }

    static android.graphics.drawable.Drawable grain(final Context c){return null;}

    /**
     * BT 风格极简焦点态（无刺眼白框）：
     *   常态 = 深灰圆角卡 (CARD)
     *   聚焦 / 选中 = 柔和微亮深灰底 (CARD_FOCUSED) + 细腻翡翠绿柔和描边
     */
    static StateListDrawable focus(){
        StateListDrawable d=new StateListDrawable();
        GradientDrawable hi=new GradientDrawable();
        hi.setColor(CARD_FOCUSED);
        hi.setCornerRadius(20f);
        hi.setStroke(3,ACCENT);
        GradientDrawable norm=new GradientDrawable();
        norm.setColor(CARD);
        norm.setCornerRadius(20f);
        for(int state:new int[]{android.R.attr.state_focused,android.R.attr.state_selected,android.R.attr.state_activated,android.R.attr.state_pressed}){
            d.addState(new int[]{state},hi);
        }
        d.addState(new int[]{},norm);
        return d;
    }

    /** 键盘专用按键背景（纯粹 BT 式无白框圆角色块切换）。 */
    static StateListDrawable keyBg(Context c,boolean accent){
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,8));
        s.addState(new int[]{android.R.attr.state_pressed},rounded(c,ACCENT_DEEP,0,0,8));
        s.addState(new int[]{android.R.attr.state_selected},rounded(c,ACCENT_SOFT,0,0,8));
        s.addState(new int[]{},rounded(c,accent?ACCENT_SOFT:CHIP,0,0,8));
        return s;
    }

    static TextView text(Context c,String value,int size){TextView t=new TextView(c);t.setText(value);t.setTextSize(size);t.setTextColor(TEXT);t.setPadding(dp(c,8),dp(c,8),dp(c,8),dp(c,8));return t;}

    static Button button(Context c,String name,Runnable action){
        Button b=new Button(c);
        b.setText(name);b.setTextColor(TEXT);b.setTextSize(14);b.setAllCaps(false);
        b.setBackground(focus());b.setMinHeight(dp(c,44));b.setPadding(dp(c,16),0,dp(c,16),0);
        b.setOnClickListener(v->action.run());
        focusable(b,c);plain(b);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(c,44));
        lp.setMargins(dp(c,4),dp(c,3),dp(c,4),dp(c,3));
        b.setLayoutParams(lp);
        return b;
    }

    static void focusable(View v,Context c){v.setFocusable(true);v.setFocusableInTouchMode(tv(c));}
    static void plain(Button b){if(Build.VERSION.SDK_INT>=21)b.setStateListAnimator(null);}
    static LinearLayout column(Context c){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);return l;}
    static TextView label(Context c,String value,int size,int color){TextView t=text(c,value,size);t.setTextColor(color);t.setPadding(0,0,0,0);return t;}
    static TextView heading(Context c,String value){TextView t=label(c,value,tv(c)?22:20,TEXT);t.setTypeface(null,Typeface.BOLD);return t;}
    static void padding(View v,int n){int p=dp(v.getContext(),n);v.setPadding(p,p,p,p);}
    static View gap(Context c,int height){View v=new View(c);v.setLayoutParams(new LinearLayout.LayoutParams(1,dp(c,height)));return v;}
    static LinearLayout row(Context c){LinearLayout l=new LinearLayout(c);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    static LinearLayout panel(Context c){LinearLayout l=column(c);l.setBackground(rounded(c,SURFACE,LINE,1,12));padding(l,16);return l;}
    static ScrollView scroll(Context c,View child){
        ScrollView s=new ScrollView(c);
        s.setFillViewport(true);s.setClipToPadding(true);s.setClipChildren(true);
        s.setVerticalScrollBarEnabled(false);
        s.setFocusable(false);s.setFocusableInTouchMode(false);
        s.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        s.addView(child);return s;
    }
    static HorizontalScrollView hScroll(Context c,View child){
        HorizontalScrollView h=new HorizontalScrollView(c);
        h.setHorizontalScrollBarEnabled(false);
        h.setFocusable(false);h.setFocusableInTouchMode(false);
        h.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        h.addView(child);return h;
    }

    /** 主按钮：BT 翡翠绿实心，聚焦柔和提亮（无白框） */
    static Button primary(Context c,String value,Runnable action){
        return primaryIcon(c,null,value,action);
    }

    /** 带矢量图标的主按钮（如立即播放、全部测活） */
    static Button primaryIcon(Context c,String iconKey,String value,Runnable action){
        Button b=button(c,value,action);
        b.setTextColor(ON_ACCENT);b.setTypeface(null,Typeface.BOLD);
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT_LIGHT,0,0,10));
        states.addState(new int[]{android.R.attr.state_pressed},rounded(c,ACCENT_DEEP,0,0,10));
        states.addState(new int[]{},rounded(c,ACCENT,0,0,10));
        b.setBackground(states);plain(b);
        if(iconKey!=null&&!iconKey.isEmpty()){
            NavIcon ic=new NavIcon(iconKey,dp(c,17),ON_ACCENT);
            ic.setBounds(0,0,dp(c,17),dp(c,17));
            b.setCompoundDrawables(ic,null,null,null);
            b.setCompoundDrawablePadding(dp(c,7));
        }
        return b;
    }

    /**
     * 详情页主行动按钮（BT 单焦点风格）：
     *   未聚焦呈柔和翠绿半透底（清晰标识主操作但不抢焦点），
     *   仅当遥控器真正聚焦到它时才亮起高饱和实心翠绿，彻底避免「两个按钮同时亮绿」。
     */
    static Button actionPrimary(Context c,String iconKey,String value,Runnable action){
        Button b=button(c,value,action);
        b.setTypeface(null,Typeface.BOLD);
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,10));
        s.addState(new int[]{android.R.attr.state_pressed},rounded(c,ACCENT_DEEP,0,0,10));
        s.addState(new int[]{},rounded(c,ACCENT_SOFT,0,0,10));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused},{android.R.attr.state_pressed},{-android.R.attr.state_focused}},
                new int[]{ON_ACCENT,ON_ACCENT,ACCENT_LIGHT}));
        if(iconKey!=null&&!iconKey.isEmpty()){
            final NavIcon ic=new NavIcon(iconKey,dp(c,16),ACCENT_LIGHT);
            ic.setBounds(0,0,dp(c,16),dp(c,16));
            b.setCompoundDrawables(ic,null,null,null);
            b.setCompoundDrawablePadding(dp(c,7));
            b.setOnFocusChangeListener((v,focused)->ic.setColor(focused?ON_ACCENT:ACCENT_LIGHT));
        }
        plain(b);
        return b;
    }

    /** 次级按钮：常态深灰圆角块，聚焦柔和翡翠绿（无白框） */
    static Button outline(Context c,String value,Runnable action){
        return outlineIcon(c,null,value,action);
    }

    /** 带矢量图标的次级按钮（如加入收藏、清空记录、重新加载） */
    static Button outlineIcon(Context c,String iconKey,String value,Runnable action){
        Button b=button(c,value,action);
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,10));
        s.addState(new int[]{android.R.attr.state_pressed},rounded(c,ACCENT_DEEP,0,0,10));
        s.addState(new int[]{},rounded(c,CHIP,0,0,10));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused},{-android.R.attr.state_focused}},
                new int[]{ON_ACCENT,TEXT}));
        if(iconKey!=null&&!iconKey.isEmpty()){
            final NavIcon ic=new NavIcon(iconKey,dp(c,16),TEXT);
            ic.setBounds(0,0,dp(c,16),dp(c,16));
            b.setCompoundDrawables(ic,null,null,null);
            b.setCompoundDrawablePadding(dp(c,7));
            b.setOnFocusChangeListener((v,focused)->ic.setColor(focused?ON_ACCENT:TEXT));
        }
        return b;
    }

    /**
     * 弹窗专用按钮：未聚焦统一为深灰，只有当前遥控器选中的那一个才亮起高亮色，
     * 彻底杜绝「两个按钮都亮绿分不清选了哪个」的问题。
     */
    static Button dialogButton(Context c,String value,boolean danger,Runnable action){
        return dialogButton(c,value,null,danger,action);
    }

    /** 带图标的弹窗按钮（单焦点高亮，图标随聚焦态自动反色） */
    static Button dialogButton(Context c,String value,String iconKey,boolean danger,Runnable action){
        Button b=button(c,value,action);
        b.setTypeface(null,Typeface.BOLD);
        int hi=danger?BAD:ACCENT;
        int restColor=danger?BAD:MUTED;
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,hi,0,0,10));
        s.addState(new int[]{android.R.attr.state_pressed},rounded(c,hi,0,0,10));
        s.addState(new int[]{},rounded(c,CHIP,0,0,10));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused},{android.R.attr.state_pressed},{-android.R.attr.state_focused}},
                new int[]{ON_ACCENT,ON_ACCENT,restColor}));
        if(iconKey!=null&&!iconKey.isEmpty()){
            final NavIcon ic=new NavIcon(iconKey,dp(c,16),restColor);
            ic.setBounds(0,0,dp(c,16),dp(c,16));
            b.setCompoundDrawables(ic,null,null,null);
            b.setCompoundDrawablePadding(dp(c,6));
            b.setOnFocusChangeListener((v,focused)->ic.setColor(focused?ON_ACCENT:restColor));
        }
        plain(b);
        return b;
    }

    /** 弱强调按钮：常态深灰圆角，选中柔和绿底，聚焦翡翠绿实心（无白框） */
    static Button soft(Context c,String value,Runnable action){
        return softIcon(c,null,value,action);
    }

    /** 带矢量图标的工具栏按钮（选中变浅绿，聚焦变深色反白） */
    static Button softIcon(Context c,String iconKey,String value,Runnable action){
        Button b=button(c,value,action);
        b.setTextSize(13);
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,10));
        s.addState(new int[]{android.R.attr.state_selected},rounded(c,ACCENT_SOFT,0,0,10));
        s.addState(new int[]{},rounded(c,CHIP,0,0,10));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused},{android.R.attr.state_selected},{-android.R.attr.state_focused}},
                new int[]{ON_ACCENT,ACCENT_LIGHT,TEXT}));
        if(iconKey!=null&&!iconKey.isEmpty()){
            final NavIcon ic=new NavIcon(iconKey,dp(c,15),TEXT);
            ic.setBounds(0,0,dp(c,15),dp(c,15));
            b.setCompoundDrawables(ic,null,null,null);
            b.setCompoundDrawablePadding(dp(c,6));
            b.setOnFocusChangeListener((v,focused)->ic.setColor(focused?ON_ACCENT:(b.isSelected()?ACCENT_LIGHT:TEXT)));
        }
        return b;
    }

    /** 面板分组小标题（带 15dp 图标 + 13sp 柔和文字，用于筛选维度标题） */
    static LinearLayout sectionTag(Context c,String iconKey,String title){
        LinearLayout r=row(c);
        if(iconKey!=null&&!iconKey.isEmpty()){
            ImageView iv=new ImageView(c);
            iv.setImageDrawable(new NavIcon(iconKey,dp(c,15),ACCENT_LIGHT));
            iv.setScaleType(ImageView.ScaleType.CENTER);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,16),dp(c,16));
            lp.setMargins(0,0,dp(c,6),0);
            r.addView(iv,lp);
        }
        TextView t=label(c,title,13,MUTED);
        t.setTypeface(null,Typeface.BOLD);
        r.addView(t);
        return r;
    }

    /** 文字按钮：无底色，聚焦变翠绿圆角胶囊（无白框） */
    static Button link(Context c,String value,Runnable action){
        Button b=button(c,value,action);
        b.setTextSize(13);b.setPadding(dp(c,12),0,dp(c,12),0);b.setMinHeight(dp(c,34));
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,999));
        s.addState(new int[]{},shape(0x00000000,0,0));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused},{-android.R.attr.state_focused}},
                new int[]{ON_ACCENT,ACCENT_LIGHT}));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(c,34));
        lp.setMargins(dp(c,3),dp(c,3),dp(c,3),dp(c,3));
        b.setLayoutParams(lp);
        return b;
    }

    /**
     * 侧栏/底栏导航项 —— 纯净 BT 风格极窄图标栏（无白框、无溢出缩放）：
     *   常态：透明灰图标；当前页：柔和深灰圆角块 + 亮白图标；聚焦：纯翡翠绿圆角块 + 纯白图标。
     */
    static Button navigation(Context c,String name,String key,Runnable action){
        Button b=button(c,name,action);
        b.setBackground(navState(c));
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused},{android.R.attr.state_selected},{-android.R.attr.state_selected}},
                new int[]{ON_ACCENT,TEXT,MUTED}));
        int iconSize=dp(c,tv(c)?22:20);
        final NavIcon icon=new NavIcon(key,iconSize);
        icon.setBounds(0,0,iconSize,iconSize);
        b.setTag(icon);
        b.setCompoundDrawables(null,icon,null,null);
        b.setGravity(Gravity.CENTER);
        b.setCompoundDrawablePadding(dp(c,tv(c)?3:2));
        b.setPadding(dp(c,4),dp(c,tv(c)?8:6),dp(c,4),dp(c,tv(c)?6:4));
        b.setTextSize(tv(c)?10:11);
        b.setSingleLine(true);
        b.setOnFocusChangeListener((v,focused)->icon.setColor(focused?ON_ACCENT:(b.isSelected()?TEXT:MUTED)));
        return b;
    }

    static void selectNav(Button b,boolean selected){
        b.setSelected(selected);
        Object tag=b.getTag();
        if(tag instanceof NavIcon)((NavIcon)tag).setColor(b.isFocused()?ON_ACCENT:(selected?TEXT:MUTED));
    }

    private static Drawable navState(Context c){
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,14));
        s.addState(new int[]{android.R.attr.state_selected},rounded(c,CHIP,0,0,14));
        s.addState(new int[]{},shape(0x00000000,0,0));
        return s;
    }

    /** 极简小漏斗筛选图标按钮（圆形无白框，激活态柔和翠绿底，聚焦态实心翠绿） */
    static Button filterIcon(Context c,boolean active,Runnable action){
        Button b=new Button(c);
        b.setSelected(active);
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,999));
        s.addState(new int[]{android.R.attr.state_selected},rounded(c,ACCENT_SOFT,0,0,999));
        s.addState(new int[]{},rounded(c,CHIP,0,0,999));
        b.setBackground(s);
        b.setMinWidth(dp(c,38));b.setMinHeight(dp(c,38));b.setPadding(dp(c,10),0,dp(c,10),0);
        final NavIcon icon=new NavIcon("filter",dp(c,18),active?ACCENT_LIGHT:TEXT);
        icon.setBounds(0,0,dp(c,18),dp(c,18));
        b.setCompoundDrawables(icon,null,null,null);
        b.setGravity(Gravity.CENTER);b.setContentDescription("筛选");
        focusable(b,c);b.setOnClickListener(v->action.run());plain(b);
        b.setOnFocusChangeListener((v,focused)->icon.setColor(focused?ON_ACCENT:(b.isSelected()?ACCENT_LIGHT:TEXT)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,38),dp(c,38));
        lp.setMargins(dp(c,6),dp(c,3),dp(c,3),dp(c,3));
        b.setLayoutParams(lp);
        return b;
    }

    /** BT 风格大屏 TV 宫格磁贴卡片（用于「我的」个人中心） */
    static LinearLayout tvTile(Context c,String iconKey,String title,String subtitle,String badge,String contentDesc,Runnable action){
        LinearLayout card=column(c);
        card.setBackground(focus());
        card.setPadding(dp(c,16),dp(c,12),dp(c,16),dp(c,12));
        focusable(card,c);card.setClickable(true);
        card.setContentDescription(contentDesc);
        card.setOnClickListener(v->action.run());

        LinearLayout top=row(c);
        FrameLayout iconBox=new FrameLayout(c);
        iconBox.setBackground(rounded(c,CHIP,0,0,10));
        final NavIcon icon=new NavIcon(iconKey,dp(c,20),ACCENT_LIGHT);
        ImageView iv=new ImageView(c);
        iv.setImageDrawable(icon);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iconBox.addView(iv,new FrameLayout.LayoutParams(-1,-1));
        top.addView(iconBox,new LinearLayout.LayoutParams(dp(c,38),dp(c,38)));
        top.addView(new View(c),new LinearLayout.LayoutParams(0,1,1));
        if(badge!=null&&!badge.isEmpty()){
            TextView bView=label(c,badge,12,ACCENT_LIGHT);
            bView.setTypeface(null,Typeface.BOLD);
            bView.setBackground(rounded(c,ACCENT_SOFT,0,0,999));
            bView.setPadding(dp(c,10),dp(c,3),dp(c,10),dp(c,3));
            top.addView(bView);
        }
        card.addView(top);
        card.addView(gap(c,8));

        TextView t=label(c,title,15,TEXT);
        t.setTypeface(null,Typeface.BOLD);t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(t);
        card.addView(gap(c,2));

        TextView sub=label(c,subtitle,12,MUTED);
        sub.setSingleLine(true);sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(sub);

        card.setOnFocusChangeListener((v,focused)->{
            iconBox.setBackground(rounded(c,focused?ACCENT:CHIP,0,0,10));
            icon.setColor(focused?ON_ACCENT:ACCENT_LIGHT);
            sub.setTextColor(focused?ACCENT_LIGHT:MUTED);
            if(tv(c))scale(v,focused?1.012f:1f);
        });
        return card;
    }

    /**
     * BT 风格紧凑片源卡片（用于「源管理」大屏 2 列高效列表）：
     *   - 单张卡片仅 2 行信息（~68dp），1080p TV 一屏可同时浏览 10 个源
     *   - 无边框暗灰圆角 + 状态圆点 + 点播/直播迷你徽标 + 右侧耗时/健康状态
     *   - 停用态整体柔和降暗，聚焦态与「我的」宫格磁贴保持完全一致
     */
    static LinearLayout sourceCard(Context c,String name,String url,boolean live,boolean enabled,
                                   String stateText,int dotColor,int stateColor,String contentDesc,
                                   Runnable onClick,Runnable onQuickToggle){
        LinearLayout card=column(c);
        card.setBackground(focus());
        card.setPadding(dp(c,14),dp(c,10),dp(c,14),dp(c,10));
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setAlpha(enabled?1f:0.55f);
        focusable(card,c);card.setClickable(true);card.setLongClickable(true);
        card.setContentDescription(contentDesc);
        card.setOnClickListener(v->onClick.run());
        if(onQuickToggle!=null){
            card.setOnLongClickListener(v->{onQuickToggle.run();return true;});
            card.setOnKeyListener((v,keyCode,event)->{
                if(keyCode==android.view.KeyEvent.KEYCODE_MENU&&event.getAction()==android.view.KeyEvent.ACTION_UP){
                    onQuickToggle.run();return true;
                }
                return false;
            });
        }

        // 第 1 行：状态圆点 + 名称 + 类型微标签 + 右侧健康/启停状态
        LinearLayout top=row(c);
        View dot=new View(c);
        dot.setBackground(circle(dotColor));
        LinearLayout.LayoutParams dotLp=new LinearLayout.LayoutParams(dp(c,8),dp(c,8));
        dotLp.setMargins(0,0,dp(c,9),0);
        top.addView(dot,dotLp);

        TextView titleView=label(c,name,15,enabled?TEXT:MUTED);
        titleView.setTypeface(null,Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(titleView,new LinearLayout.LayoutParams(0,-2,1));

        TextView kind=label(c,live?"直播":"点播",10,live?ACCENT_LIGHT:MUTED);
        kind.setTypeface(null,Typeface.BOLD);
        kind.setBackground(rounded(c,live?ACCENT_SOFT:CHIP,0,0,6));
        kind.setPadding(dp(c,6),dp(c,2),dp(c,6),dp(c,2));
        LinearLayout.LayoutParams kindLp=new LinearLayout.LayoutParams(-2,-2);
        kindLp.setMargins(dp(c,8),0,dp(c,8),0);
        top.addView(kind,kindLp);

        TextView stateView=label(c,stateText,11,stateColor);
        stateView.setTypeface(null,Typeface.BOLD);
        stateView.setSingleLine(true);
        top.addView(stateView);

        card.addView(top);
        card.addView(gap(c,4));

        // 第 2 行：精简地址（与名称左对齐）
        TextView urlView=label(c,url,11,FAINT);
        urlView.setSingleLine(true);
        urlView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        urlView.setPadding(dp(c,17),0,0,0);
        card.addView(urlView);

        card.setOnFocusChangeListener((v,focused)->{
            card.setAlpha(focused?1f:(enabled?1f:0.55f));
            urlView.setTextColor(focused?MUTED:FAINT);
        });
        return card;
    }

    /** 图标按钮（无白框，纯色柔和圆角切换） */
    static Button icon(Context c,String key,String label,Runnable action){
        Button b=new Button(c);
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,10));
        s.addState(new int[]{},rounded(c,CHIP,0,0,10));
        b.setBackground(s);
        b.setMinWidth(dp(c,42));b.setMinHeight(dp(c,42));b.setPadding(dp(c,10),0,dp(c,10),0);
        final NavIcon icon=new NavIcon(key,dp(c,20),TEXT);
        icon.setBounds(0,0,dp(c,20),dp(c,20));
        b.setCompoundDrawables(icon,null,null,null);
        b.setGravity(Gravity.CENTER);b.setContentDescription(label);
        focusable(b,c);b.setOnClickListener(v->action.run());plain(b);
        b.setOnFocusChangeListener((v,focused)->icon.setColor(focused?ON_ACCENT:TEXT));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,42),dp(c,42));
        lp.setMargins(dp(c,3),dp(c,3),dp(c,6),dp(c,3));
        b.setLayoutParams(lp);
        return b;
    }

    static TextView tag(Context c,String value){
        TextView t=text(c,value,12);t.setTextColor(MUTED);
        t.setBackground(rounded(c,CHIP,0,0,6));
        t.setPadding(dp(c,10),dp(c,4),dp(c,10),dp(c,4));t.setSingleLine(true);return t;
    }
    static TextView tagPair(Context c,String key,String value){
        TextView t=tag(c,key+" · "+value);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
        lp.setMargins(0,0,dp(c,8),0);t.setLayoutParams(lp);
        return t;
    }

    /** 可切换胶囊：纯色 BT 风格，无白框 */
    static Button chipOutline(Context c,String name,boolean active,Runnable action){
        Button b=button(c,name,action);
        b.setTextSize(13);b.setSingleLine(true);b.setEllipsize(android.text.TextUtils.TruncateAt.END);b.setMaxWidth(dp(c,220));b.setSelected(active);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(c,38));b.setPadding(dp(c,14),0,dp(c,14),0);
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_selected,android.R.attr.state_focused},rounded(c,ACCENT_LIGHT,0,0,999));
        s.addState(new int[]{android.R.attr.state_selected},rounded(c,ACCENT_SOFT,0,0,999));
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,999));
        s.addState(new int[]{},rounded(c,CHIP,0,0,999));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_selected,android.R.attr.state_focused},{android.R.attr.state_selected},{android.R.attr.state_focused},{-android.R.attr.state_selected}},
                new int[]{ON_ACCENT,ACCENT_LIGHT,ON_ACCENT,MUTED}));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(c,38));
        lp.setMargins(dp(c,3),dp(c,3),dp(c,5),dp(c,3));
        b.setLayoutParams(lp);
        plain(b);
        return b;
    }

    /** 剧集方块按钮：纯色切换，无白框（清除系统默认 minWidth，避免窄屏/长标题撑破列宽） */
    static Button chipSolid(Context c,String name,boolean active,Runnable action){
        Button b=button(c,name,action);
        b.setTextSize(13);b.setSingleLine(true);b.setMaxLines(1);b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setHorizontallyScrolling(false);
        b.setMinWidth(0);b.setMinimumWidth(0);
        b.setPadding(dp(c,8),0,dp(c,8),0);
        b.setSelected(active);
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_selected,android.R.attr.state_focused},rounded(c,ACCENT_LIGHT,0,0,8));
        s.addState(new int[]{android.R.attr.state_selected},rounded(c,ACCENT_SOFT,0,0,8));
        s.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT,0,0,8));
        s.addState(new int[]{},rounded(c,CHIP,0,0,8));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_selected,android.R.attr.state_focused},{android.R.attr.state_selected},{android.R.attr.state_focused},{-android.R.attr.state_selected}},
                new int[]{ON_ACCENT,ACCENT_LIGHT,ON_ACCENT,MUTED}));
        plain(b);
        return b;
    }

    static LinearLayout searchField(Context c,String hint,EditText field,Runnable action){
        LinearLayout row=new LinearLayout(c);row.setOrientation(LinearLayout.HORIZONTAL);
        int h=dp(c,tv(c)?48:46);
        EditText e=field!=null?field:input(c,hint);
        e.setBackground(null);e.setPadding(dp(c,14),0,dp(c,8),0);e.setSingleLine(true);
        e.setTextSize(16);e.setTextColor(TEXT);e.setHintTextColor(FAINT);
        if(e.getHint()==null||e.getHint().length()==0)e.setHint(hint);

        ImageButton clear=new ImageButton(c);
        NavIcon cross=new NavIcon("close",dp(c,18),MUTED);
        clear.setImageDrawable(cross);clear.setScaleType(ImageView.ScaleType.CENTER);
        clear.setPadding(0,0,0,0);clear.setBackground(null);clear.setContentDescription("清除搜索词");
        focusable(clear,c);clear.setVisibility(View.GONE);
        if(Build.VERSION.SDK_INT>=21)clear.setStateListAnimator(null);
        clear.setOnClickListener(v->e.setText(""));
        clear.setOnFocusChangeListener((v,focused)->{
            clear.setBackground(focused?rounded(c,ACCENT,ON_ACCENT,1,8):null);
            cross.setColor(focused?ON_ACCENT:MUTED);
        });

        LinearLayout inputBox=new LinearLayout(c);inputBox.setOrientation(LinearLayout.HORIZONTAL);inputBox.setGravity(Gravity.CENTER_VERTICAL);
        inputBox.setPadding(dp(c,4),0,dp(c,4),0);
        inputBox.setBackground(rounded(c,CARD,LINE,1,10));
        inputBox.addView(e,new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout.LayoutParams clearLp=new LinearLayout.LayoutParams(dp(c,38),dp(c,38));
        inputBox.addView(clear,clearLp);
        LinearLayout.LayoutParams inLp=new LinearLayout.LayoutParams(0,h,1);
        inLp.setMargins(0,0,dp(c,8),0);
        row.addView(inputBox,inLp);

        ImageButton go=new ImageButton(c);
        NavIcon glass=new NavIcon("search",dp(c,22),ON_ACCENT);
        go.setImageDrawable(glass);go.setScaleType(ImageView.ScaleType.CENTER);
        go.setPadding(0,0,0,0);
        StateListDrawable goBg=new StateListDrawable();
        goBg.addState(new int[]{android.R.attr.state_focused},rounded(c,ACCENT_LIGHT,ON_ACCENT,2,10));
        goBg.addState(new int[]{},rounded(c,ACCENT,0,0,10));
        go.setBackground(goBg);go.setContentDescription("搜索");
        focusable(go,c);go.setOnClickListener(v->action.run());
        if(Build.VERSION.SDK_INT>=21)go.setStateListAnimator(null);
        row.addView(go,new LinearLayout.LayoutParams(dp(c,56),h));

        e.setOnFocusChangeListener((v,focused)->inputBox.setBackground(rounded(c,focused?CARD_FOCUSED:CARD,focused?ACCENT_LIGHT:LINE,focused?2:1,10)));
        e.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int cc){}
            public void onTextChanged(CharSequence s,int a,int b,int cc){}
            public void afterTextChanged(android.text.Editable s){clear.setVisibility(s.length()==0?View.GONE:View.VISIBLE);}
        });
        clear.setVisibility(e.getText().length()==0?View.GONE:View.VISIBLE);
        e.setOnEditorActionListener((v,id,event)->{if(id==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH){action.run();return true;}return false;});
        return row;
    }

    static LinearLayout topBar(Context c,String title,Runnable back,Runnable home){
        LinearLayout bar=row(c);
        bar.setPadding(dp(c,14),dp(c,10),dp(c,14),dp(c,10));
        if(back!=null)bar.addView(icon(c,"back","返回上一页",back));
        TextView titleView=heading(c,title);titleView.setSingleLine(true);titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(titleView,new LinearLayout.LayoutParams(0,-2,1));
        if(home!=null)bar.addView(icon(c,"home","回首页",home));
        return bar;
    }

    static void inset(android.app.Activity a,View root){
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{safeInsets(v,insets);return insets;});
        if(tv(a))a.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    static void insetDark(android.app.Activity a,View root){
        root.setBackgroundColor(DARK);
        root.setOnApplyWindowInsetsListener((v,insets)->{safeInsets(v,insets);return insets;});
        if(tv(a))a.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private static void safeInsets(View v,android.view.WindowInsets insets){try{applyInsets(v,insets);}catch(Throwable ignored){}}
    private static void applyInsets(View v,android.view.WindowInsets insets){
        int left,top,right,bottom;
        if(Build.VERSION.SDK_INT>=35){
            android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
            left=bars.left;top=bars.top;right=bars.right;bottom=bars.bottom;
            if(insets.isVisible(android.view.WindowInsets.Type.ime()))bottom=Math.max(bottom,insets.getInsets(android.view.WindowInsets.Type.ime()).bottom);
        }else{
            left=insets.getSystemWindowInsetLeft();top=insets.getSystemWindowInsetTop();
            right=insets.getSystemWindowInsetRight();bottom=insets.getSystemWindowInsetBottom();
        }
        v.setPadding(left,top,right,bottom);
    }

    // 8 组高级莫兰迪暗灰微渐变色板（无封面卡片按片名哈希稳定取色）
    private static final int[][] MORANDI_PALETTE = {
        {Color.rgb(52, 66, 80), Color.rgb(32, 40, 50)},   // 莫兰迪雾蓝
        {Color.rgb(46, 66, 60), Color.rgb(30, 42, 38)},   // 莫兰迪松绿
        {Color.rgb(62, 54, 74), Color.rgb(40, 34, 49)},   // 莫兰迪烟紫
        {Color.rgb(70, 56, 52), Color.rgb(46, 36, 34)},   // 莫兰迪陶灰
        {Color.rgb(49, 56, 76), Color.rgb(32, 37, 52)},   // 莫兰迪靛灰
        {Color.rgb(60, 66, 50), Color.rgb(39, 43, 33)},   // 莫兰迪橄榄
        {Color.rgb(72, 54, 63), Color.rgb(47, 35, 41)},   // 莫兰迪藕荷
        {Color.rgb(45, 65, 70), Color.rgb(29, 42, 46)}    // 莫兰迪青岩
    };

    /**
     * 为无封面海报生成高级莫兰迪色渐变底 + 居中大号首字 / 短台标（如 东、狂、CCTV3、CGTN）。
     */
    static void bindMorandiPlaceholder(Context c,FrameLayout art,LinearLayout placeholderBox,Catalog.Item item){
        String title=item==null||item.title==null?"":item.title.trim();
        int idx=Math.abs(title.hashCode())%MORANDI_PALETTE.length;
        int[] pair=MORANDI_PALETTE[idx];
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,pair);
        bg.setCornerRadius(dp(c,8));
        art.setBackground(bg);

        if(placeholderBox.getChildCount()<3)return;
        TextView glyph=(TextView)placeholderBox.getChildAt(0);
        TextView kind=(TextView)placeholderBox.getChildAt(2);
        String mark=monogramOf(title);
        glyph.setText(mark);
        glyph.setTextSize(mark.length()<=1?38:(mark.length()<=3?24:18));
        String kindLabel=item!=null&&item.live?"LIVE":(item!=null&&!item.category.isEmpty()?item.category:"影视");
        kind.setText(kindLabel);
    }

    /** 提取优雅首字或短台标：CCTV3/CGTN/HBO 等短英文台标整段显示，中文取首个汉字。 */
    static String monogramOf(String title){
        if(title==null||title.trim().isEmpty())return "彬";
        String s=title.trim();
        // 去掉开头的符号（如《、[）
        int start=0;
        while(start<s.length()&&!Character.isLetterOrDigit(s.charAt(start)))start++;
        if(start>=s.length())return s.substring(0,1);
        String rest=s.substring(start);
        // 英文/数字台标（如 CCTV3, CGTN, CCTV-1, HBO）
        StringBuilder ascii=new StringBuilder();
        for(int i=0;i<rest.length()&&ascii.length()<6;i++){
            char ch=rest.charAt(i);
            if((ch>='A'&&ch<='Z')||(ch>='a'&&ch<='z')||(ch>='0'&&ch<='9')||ch=='+'||ch=='-'){
                ascii.append(ch);
            }else break;
        }
        if(ascii.length()>=2){
            String token=ascii.toString().replaceAll("^-+|-+$","");
            if(token.length()>=2)return token.toUpperCase(java.util.Locale.ROOT);
        }
        return rest.substring(0,1);
    }

    /**
     * 暗夜影院海报卡：
     *   圆角深灰卡片 + 8dp 圆角海报裁剪（无封面时自动呈现莫兰迪渐变动感首字封面）
     *   + 深半透评分角标 + 聚焦细腻翠绿柔边 + 1.025x 平滑缩放。
     */
    static View poster(Context c,Catalog.Item item,int width,Runnable click){
        LinearLayout card=column(c);
        card.setBackground(focus());
        card.setPadding(dp(c,4),dp(c,4),dp(c,4),dp(c,8));
        focusable(card,c);card.setClickable(true);card.setContentDescription(item.title);
        card.setOnClickListener(v->click.run());

        FrameLayout art=new FrameLayout(c);
        clipRound(art,8);

        // 优雅莫兰迪首字占位层（层级固定：index 0 = placeholderBox, index 1 = image, index 2 = rating）
        LinearLayout placeholderBox=column(c);
        placeholderBox.setGravity(Gravity.CENTER);
        placeholderBox.setPadding(dp(c,10),dp(c,10),dp(c,10),dp(c,10));
        TextView glyph=label(c,"",38,0xDDF3F6FA);
        glyph.setTypeface(null,Typeface.BOLD);
        glyph.setGravity(Gravity.CENTER);
        glyph.setSingleLine(true);
        placeholderBox.addView(glyph);
        View line=new View(c);
        line.setBackgroundColor(0x40FFFFFF);
        LinearLayout.LayoutParams lineLp=new LinearLayout.LayoutParams(dp(c,24),dp(c,2));
        lineLp.setMargins(0,dp(c,8),0,dp(c,6));
        placeholderBox.addView(line,lineLp);
        TextView kind=label(c,"",10,0x88E8EDF5);
        kind.setGravity(Gravity.CENTER);
        kind.setSingleLine(true);
        placeholderBox.addView(kind);
        bindMorandiPlaceholder(c,art,placeholderBox,item);
        art.addView(placeholderBox,new FrameLayout.LayoutParams(-1,-1));

        ImageView image=new ImageView(c);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(image,new FrameLayout.LayoutParams(-1,-1));

        String badgeText=cleanBadge(item.rating,item.year);
        TextView rating=label(c,badgeText,11,RATING);
        rating.setTypeface(null,Typeface.BOLD);
        rating.setBackground(rounded(c,0xCC101318,0,0,6));
        rating.setPadding(dp(c,7),dp(c,2),dp(c,7),dp(c,2));
        FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.RIGHT);
        badge.setMargins(0,dp(c,6),dp(c,6),0);
        art.addView(rating,badge);
        if(badgeText.isEmpty())rating.setVisibility(View.GONE);
        if(!item.poster.isEmpty())Images.load(c,item.poster,image);

        card.addView(art,new LinearLayout.LayoutParams(-1,dp(c,width*14/10)));
        TextView title=label(c,item.title,tv(c)?15:13,TEXT);
        title.setTypeface(null,Typeface.BOLD);title.setMaxLines(1);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(dp(c,6),dp(c,8),dp(c,4),0);
        card.addView(title);

        String subtitle=!item.remarks.isEmpty()?item.remarks:(!item.category.isEmpty()?item.category:item.sourceName);
        TextView sub=label(c,subtitle,11,MUTED);sub.setTextColor(cardText());
        sub.setMaxLines(1);sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setPadding(dp(c,6),dp(c,3),dp(c,4),0);
        card.addView(sub);

        card.setOnFocusChangeListener((v,focused)->{if(tv(c))scale(v,focused?1.025f:1f);});
        return card;
    }

    static ColorStateList cardText(){
        return new ColorStateList(
                new int[][]{{android.R.attr.state_selected},{android.R.attr.state_focused},{-android.R.attr.state_selected,-android.R.attr.state_focused}},
                new int[]{ACCENT_LIGHT,ACCENT_LIGHT,MUTED});
    }

    static void scale(View v,float value){
        float from=v.getScaleX();
        if(Math.abs(from-value)<0.001f)return;
        Object prev=v.getTag(0x7f0e0001);
        if(prev instanceof android.animation.ValueAnimator)((android.animation.ValueAnimator)prev).cancel();
        android.animation.ValueAnimator animator=android.animation.ValueAnimator.ofFloat(from,value);
        animator.setDuration(130);
        animator.addUpdateListener(a->{
            Object val=a.getAnimatedValue();
            if(val==null)return;
            float f=(Float)val;
            if(v.isShown()||f==value){v.setScaleX(f);v.setScaleY(f);}
        });
        v.setTag(0x7f0e0001,animator);
        animator.start();
    }

    static void fade(View v,float to,int duration,Runnable end){
        android.animation.ValueAnimator animator=android.animation.ValueAnimator.ofFloat(v.getAlpha(),to);
        animator.setDuration(duration);
        animator.addUpdateListener(a->{Object value=a.getAnimatedValue();if(value==null)return;float f=(Float)value;if(v.isShown()||f==to)v.setAlpha(f);});
        animator.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator animation){if(end!=null)end.run();}
        });
        animator.start();
    }

    static void rebindPoster(Context c,View card,Catalog.Item item,Runnable click){
        if(!(card instanceof LinearLayout))return;
        LinearLayout root=(LinearLayout)card;
        if(root.getChildCount()<3||!(root.getChildAt(0) instanceof FrameLayout))return;
        FrameLayout art=(FrameLayout)root.getChildAt(0);
        if(art.getChildCount()<3)return;
        if(art.getChildAt(0) instanceof LinearLayout){
            bindMorandiPlaceholder(c,art,(LinearLayout)art.getChildAt(0),item);
        }
        ImageView image=(ImageView)art.getChildAt(1);
        TextView rating=(TextView)art.getChildAt(2);
        TextView title=(TextView)root.getChildAt(1);
        TextView sub=(TextView)root.getChildAt(2);
        card.setContentDescription(item.title);
        card.setOnClickListener(v->click.run());
        String badge=cleanBadge(item.rating,item.year);
        rating.setText(badge);rating.setVisibility(badge.isEmpty()?View.GONE:View.VISIBLE);
        title.setText(item.title);
        String subtitle=!item.remarks.isEmpty()?item.remarks:(!item.category.isEmpty()?item.category:item.sourceName);
        sub.setText(subtitle);
        if(!item.poster.isEmpty())Images.load(c,item.poster,image);
        else{image.setTag(null);image.setImageDrawable(null);}
    }

    static String cleanBadge(String rating,String year){
        String r=rating==null?"":rating.trim();
        if(!r.isEmpty()&&!r.equals("0")&&!r.equals("0.0")&&!r.equals("0.00"))return r;
        String y=year==null?"":year.trim();
        return (!y.isEmpty()&&!y.equals("0"))?y:"";
    }
    static void markChip(LinearLayout row,String text){for(int n=0;n<row.getChildCount();n++)if(row.getChildAt(n) instanceof Button){Button b=(Button)row.getChildAt(n);b.setSelected(text.equals(b.getText().toString()));}}
    static EditText input(Context c,String hint){
        EditText e=new EditText(c);
        e.setSingleLine(true);e.setTextSize(16);e.setTextColor(TEXT);e.setHintTextColor(FAINT);e.setHint(hint);
        e.setBackground(rounded(c,CARD,LINE,1,10));e.setPadding(dp(c,14),dp(c,10),dp(c,14),dp(c,10));
        return e;
    }
    static void message(Context c,String text){UiDialog.message((Activity)c,"提示",text);}
    static void toast(Context c,String text){Toast.makeText(c,text,Toast.LENGTH_SHORT).show();}
}
