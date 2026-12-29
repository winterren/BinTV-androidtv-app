package com.wangshaojie.libretv;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/**
 * 线性图标集（24×24 网格，1.9 描边，round 端点）。
 * 暗夜影院主题：聚焦/激活高亮柔和白或翡翠绿，常态中性冷灰。
 */
final class NavIcon extends Drawable {
    private final String name;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);private final int size;private int forced;
    NavIcon(String name,int size){this(name,size,0);}
    NavIcon(String name,int size,int forced){this.name=name;this.size=size;this.forced=forced;}
    void setColor(int color){this.forced=color;invalidateSelf();}
    @Override public boolean isStateful(){return forced==0;}
    @Override protected boolean onStateChange(int[] states){invalidateSelf();return true;}
    @Override public void draw(Canvas canvas){
        canvas.save();
        canvas.translate(getBounds().left,getBounds().top);
        canvas.scale(getBounds().width()/24f,getBounds().height()/24f);
        boolean active=false;
        for(int state:getState())if(state==android.R.attr.state_selected||state==android.R.attr.state_focused||state==android.R.attr.state_activated)active=true;
        paint.setColor(forced!=0?forced:(active?Ui.ON_ACCENT:Ui.MUTED));
        boolean solid=solid(name);
        paint.setStyle(solid?Paint.Style.FILL:Paint.Style.STROKE);
        paint.setStrokeWidth(name.equals("search")?2.2f:1.85f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);

        if(name.equals("strawhat")){
            // 极简单色草帽简笔画（与桌面图标一致）
            Path crown=new Path();
            crown.moveTo(6.6f,13.5f);
            crown.cubicTo(7.1f,6.2f,16.9f,6.2f,17.4f,13.5f);
            canvas.drawPath(crown,paint);
            Path band=new Path();
            band.moveTo(7.2f,11.8f);
            band.quadTo(12f,13.4f,16.8f,11.8f);
            canvas.drawPath(band,paint);
            Path brim=new Path();
            brim.moveTo(2.4f,14.2f);
            brim.cubicTo(7.5f,17.5f,16.5f,17.5f,21.6f,14.2f);
            canvas.drawPath(brim,paint);
            Path leftBack=new Path();
            leftBack.moveTo(2.4f,14.2f);leftBack.quadTo(4.0f,12.2f,6.6f,13.2f);
            canvas.drawPath(leftBack,paint);
            Path rightBack=new Path();
            rightBack.moveTo(21.6f,14.2f);rightBack.quadTo(20.0f,12.2f,17.4f,13.2f);
            canvas.drawPath(rightBack,paint);
        } else if(name.equals("home")){
            Path p=new Path();
            p.moveTo(3,11);p.lineTo(12,3.2f);p.lineTo(21,11);
            p.moveTo(5.5f,10);p.lineTo(5.5f,20.5f);p.lineTo(10,20.5f);p.lineTo(10,15);p.lineTo(14,15);p.lineTo(14,20.5f);p.lineTo(18.5f,20.5f);p.lineTo(18.5f,10);
            canvas.drawPath(p,paint);
        } else if(name.equals("movie")){
            // 场记板图标（致敬 BT 侧栏）
            canvas.drawRoundRect(3.2f,5.5f,20.8f,19.8f,2.6f,2.6f,paint);
            canvas.drawLine(3.2f,10f,20.8f,10f,paint);
            canvas.drawLine(8.2f,5.5f,6.2f,10f,paint);
            canvas.drawLine(13.2f,5.5f,11.2f,10f,paint);
            canvas.drawLine(18.0f,5.5f,16.0f,10f,paint);
        } else if(name.equals("tv")){
            // 剧集/荧幕图标
            canvas.drawRoundRect(3f,4.5f,21f,16.8f,2.8f,2.8f,paint);
            canvas.drawLine(8.5f,20.2f,15.5f,20.2f,paint);
            canvas.drawLine(12f,16.8f,12f,20.2f,paint);
            Path playTri=new Path();
            playTri.moveTo(10.2f,8.4f);playTri.lineTo(15.2f,10.7f);playTri.lineTo(10.2f,13.0f);playTri.close();
            canvas.drawPath(playTri,paint);
        } else if(name.equals("back")){
            Path p=new Path();p.moveTo(15,19);p.lineTo(8,12);p.lineTo(15,5);canvas.drawPath(p,paint);
        } else if(name.equals("search")||name.equals("vod")){
            canvas.drawCircle(10.5f,10.5f,6.2f,paint);canvas.drawLine(15.2f,15.2f,20.5f,20.5f,paint);
        } else if(name.equals("filter")){
            // 极简小漏斗筛选图标
            Path p=new Path();
            p.moveTo(3.5f,5.5f);p.lineTo(20.5f,5.5f);p.lineTo(14.2f,12.5f);p.lineTo(14.2f,18.5f);p.lineTo(9.8f,20.2f);p.lineTo(9.8f,12.5f);p.close();
            canvas.drawPath(p,paint);
        } else if(name.equals("history")){
            // 时钟图标（观看记录）
            canvas.drawCircle(12f,12f,8.2f,paint);
            canvas.drawLine(12f,7.5f,12f,12.2f,paint);
            canvas.drawLine(12f,12.2f,15.5f,14.2f,paint);
        } else if(name.equals("sources")){
            // 堆叠图层（源管理）
            Path top=new Path();top.moveTo(12f,4.5f);top.lineTo(20f,8.5f);top.lineTo(12f,12.5f);top.lineTo(4f,8.5f);top.close();canvas.drawPath(top,paint);
            Path mid=new Path();mid.moveTo(4.5f,12.8f);mid.lineTo(12f,16.5f);mid.lineTo(19.5f,12.8f);canvas.drawPath(mid,paint);
            Path bot=new Path();bot.moveTo(4.5f,16.8f);bot.lineTo(12f,20.5f);bot.lineTo(19.5f,16.8f);canvas.drawPath(bot,paint);
        } else if(name.equals("probe")){
            // 脉搏测活图标
            Path p=new Path();
            p.moveTo(3f,12.5f);p.lineTo(7.5f,12.5f);p.lineTo(10f,6.5f);p.lineTo(13.8f,18f);p.lineTo(16.5f,12.5f);p.lineTo(21f,12.5f);
            canvas.drawPath(p,paint);
        } else if(name.equals("discover")){
            // 指南针（片单来源）
            canvas.drawCircle(12f,12f,8.2f,paint);
            Path needle=new Path();needle.moveTo(15.2f,8.8f);needle.lineTo(13.3f,13.3f);needle.lineTo(8.8f,15.2f);needle.lineTo(10.7f,10.7f);needle.close();
            canvas.drawPath(needle,paint);
        } else if(name.equals("transfer")){
            // 导入导出（双向箭头）
            canvas.drawLine(4.5f,8.5f,19.5f,8.5f,paint);
            canvas.drawLine(15.5f,5f,19.5f,8.5f,paint);canvas.drawLine(15.5f,12f,19.5f,8.5f,paint);
            canvas.drawLine(19.5f,15.5f,4.5f,15.5f,paint);
            canvas.drawLine(8.5f,12f,4.5f,15.5f,paint);canvas.drawLine(8.5f,19f,4.5f,15.5f,paint);
        } else if(name.equals("close")){
            canvas.drawLine(6,6,18,18,paint);canvas.drawLine(18,6,6,18,paint);
        } else if(name.equals("live")){
            canvas.drawRoundRect(3,6.2f,21,19.2f,3,3,paint);
            canvas.drawLine(8.2f,2.5f,12,6.2f,paint);
            canvas.drawLine(15.8f,2.5f,12,6.2f,paint);
            canvas.drawCircle(12,12.7f,2.0f,paint);
        } else if(name.equals("backspace")){
            Path p=new Path();
            p.moveTo(9,6);p.lineTo(20.5f,6);p.lineTo(20.5f,18);p.lineTo(9,18);p.lineTo(3.5f,12);p.close();
            canvas.drawPath(p,paint);
            canvas.drawLine(12.2f,9.4f,16.8f,14.6f,paint);
            canvas.drawLine(16.8f,9.4f,12.2f,14.6f,paint);
        } else if(name.equals("keyboard")){
            canvas.drawRoundRect(2.8f,5.5f,21.2f,18.5f,2.4f,2.4f,paint);
            canvas.drawLine(6.2f,9.5f,7.4f,9.5f,paint);canvas.drawLine(10.2f,9.5f,11.4f,9.5f,paint);canvas.drawLine(14.2f,9.5f,15.4f,9.5f,paint);canvas.drawLine(17.6f,9.5f,18.2f,9.5f,paint);
            canvas.drawLine(7.5f,14.5f,16.5f,14.5f,paint);
        } else if(name.equals("play")){
            Path p=new Path();p.moveTo(7,4.5f);p.lineTo(19.5f,12);p.lineTo(7,19.5f);p.close();canvas.drawPath(p,paint);
        } else if(name.equals("pause")){
            canvas.drawRect(6.5f,4.5f,10.5f,19.5f,paint);canvas.drawRect(13.5f,4.5f,17.5f,19.5f,paint);
        } else if(name.equals("next")){
            Path p=new Path();p.moveTo(4,5);p.lineTo(14.5f,12);p.lineTo(4,19);p.close();canvas.drawPath(p,paint);canvas.drawRect(16.5f,5,19.5f,19,paint);
        } else if(name.equals("prev")){
            Path p=new Path();p.moveTo(20,5);p.lineTo(9.5f,12);p.lineTo(20,19);p.close();canvas.drawPath(p,paint);canvas.drawRect(4.5f,5,7.5f,19,paint);
        } else if(name.equals("list")){
            for(int row=0;row<3;row++){float y=7+row*5;canvas.drawLine(3.5f,y-1.6f,3.5f,y+1.6f,paint);canvas.drawLine(7.5f,y,20.5f,y,paint);}
        } else if(name.equals("speed")){
            canvas.drawArc(new RectF(3.5f,5f,20.5f,22f),180,180,false,paint);canvas.drawLine(12f,14f,16.8f,8.6f,paint);canvas.drawCircle(12f,14f,1.3f,paint);
        } else if(name.equals("aspect")){
            canvas.drawRoundRect(3f,6f,21f,18f,2f,2f,paint);canvas.drawLine(7f,12f,17f,12f,paint);canvas.drawLine(9f,10f,7f,12f,paint);canvas.drawLine(9f,14f,7f,12f,paint);canvas.drawLine(15f,10f,17f,12f,paint);canvas.drawLine(15f,14f,17f,12f,paint);
        } else if(name.equals("star")){
            Path p=new Path();p.moveTo(12,3.2f);p.lineTo(14.5f,9.2f);p.lineTo(21,9.9f);p.lineTo(16.1f,14.2f);p.lineTo(17.5f,20.6f);p.lineTo(12,17.2f);p.lineTo(6.5f,20.6f);p.lineTo(7.9f,14.2f);p.lineTo(3,9.9f);p.lineTo(9.5f,9.2f);p.close();canvas.drawPath(p,paint);
        } else if(name.equals("fullscreen")){
            canvas.drawLine(3f,9f,3f,3f,paint);canvas.drawLine(3f,3f,9f,3f,paint);canvas.drawLine(15f,3f,21f,3f,paint);canvas.drawLine(21f,3f,21f,9f,paint);canvas.drawLine(21f,15f,21f,21f,paint);canvas.drawLine(21f,21f,15f,21f,paint);canvas.drawLine(9f,21f,3f,21f,paint);canvas.drawLine(3f,21f,3f,15f,paint);
        } else if(name.equals("exitfullscreen")){
            canvas.drawLine(6.5f,3f,3f,6.5f,paint);canvas.drawLine(3f,3f,3f,6.5f,paint);canvas.drawLine(17.5f,3f,21f,6.5f,paint);canvas.drawLine(21f,3f,21f,6.5f,paint);canvas.drawLine(21f,17.5f,21f,21f,paint);canvas.drawLine(17.5f,21f,21f,17.5f,paint);canvas.drawLine(6.5f,21f,3f,17.5f,paint);canvas.drawLine(3f,21f,3f,17.5f,paint);
        } else if(name.equals("swap")){
            canvas.drawLine(3.5f,8.5f,18,8.5f,paint);Path a1=new Path();a1.moveTo(18,8.5f);a1.lineTo(14,5.6f);a1.lineTo(14,11.4f);a1.close();canvas.drawPath(a1,paint);canvas.drawLine(20.5f,15.5f,6,15.5f,paint);Path a2=new Path();a2.moveTo(6,15.5f);a2.lineTo(10,12.6f);a2.lineTo(10,18.4f);a2.close();canvas.drawPath(a2,paint);
        } else if(name.equals("more")){
            canvas.drawCircle(6f,12f,1.7f,paint);canvas.drawCircle(12f,12f,1.7f,paint);canvas.drawCircle(18f,12f,1.7f,paint);
        } else if(name.equals("retry")){
            canvas.drawArc(new RectF(4f,4f,20f,20f),40,285,false,paint);Path head=new Path();head.moveTo(15.2f,2.6f);head.lineTo(20.4f,7.4f);head.lineTo(13.6f,8.2f);head.close();canvas.drawPath(head,paint);
        } else if(name.equals("lock")){
            canvas.drawRoundRect(5f,10.5f,19f,20f,2f,2f,paint);canvas.drawArc(new RectF(7.5f,3.5f,16.5f,12.5f),180,180,false,paint);
        } else if(name.equals("sort")){
            // 排序（上下双向箭头）
            canvas.drawLine(8f,5f,8f,19f,paint);
            canvas.drawLine(4.8f,8.2f,8f,5f,paint);canvas.drawLine(11.2f,8.2f,8f,5f,paint);
            canvas.drawLine(16f,19f,16f,5f,paint);
            canvas.drawLine(12.8f,15.8f,16f,19f,paint);canvas.drawLine(19.2f,15.8f,16f,19f,paint);
        } else if(name.equals("tag")){
            // 类型（四宫格分类）
            canvas.drawRoundRect(4f,4f,10.5f,10.5f,1.8f,1.8f,paint);
            canvas.drawRoundRect(13.5f,4f,20f,10.5f,1.8f,1.8f,paint);
            canvas.drawRoundRect(4f,13.5f,10.5f,20f,1.8f,1.8f,paint);
            canvas.drawRoundRect(13.5f,13.5f,20f,20f,1.8f,1.8f,paint);
        } else if(name.equals("globe")){
            // 地区（极简地球经纬线）
            canvas.drawCircle(12f,12f,8.2f,paint);
            canvas.drawLine(3.8f,12f,20.2f,12f,paint);
            canvas.drawOval(new RectF(8.2f,3.8f,15.8f,20.2f),paint);
        } else if(name.equals("check")){
            // 勾选确认
            Path p=new Path();p.moveTo(4.8f,12.5f);p.lineTo(9.8f,17.5f);p.lineTo(19.5f,7f);canvas.drawPath(p,paint);
        } else if(name.equals("trash")){
            // 垃圾桶（清理缓存 / 清空 / 删除）
            canvas.drawLine(4.5f,7f,19.5f,7f,paint);
            canvas.drawLine(9.5f,4.5f,14.5f,4.5f,paint);
            canvas.drawRoundRect(6.5f,7f,17.5f,19.8f,1.8f,1.8f,paint);
            canvas.drawLine(10f,10.5f,10f,16.5f,paint);
            canvas.drawLine(14f,10.5f,14f,16.5f,paint);
        } else if(name.equals("plus")){
            // 添加（加号）
            canvas.drawLine(12f,5f,12f,19f,paint);canvas.drawLine(5f,12f,19f,12f,paint);
        } else if(name.equals("exit")){
            // 退出（门框向右箭头）
            Path door=new Path();door.moveTo(11f,4.5f);door.lineTo(5.5f,4.5f);door.lineTo(5.5f,19.5f);door.lineTo(11f,19.5f);canvas.drawPath(door,paint);
            canvas.drawLine(10.5f,12f,19.5f,12f,paint);
            canvas.drawLine(15.8f,8.4f,19.5f,12f,paint);canvas.drawLine(15.8f,15.6f,19.5f,12f,paint);
        } else if(name.equals("update")){
            // 检查更新（向下下载箭头 + 托盘）
            canvas.drawLine(12f,4.5f,12f,14.5f,paint);
            canvas.drawLine(8.2f,10.8f,12f,14.5f,paint);canvas.drawLine(15.8f,10.8f,12f,14.5f,paint);
            Path tray=new Path();tray.moveTo(5f,15.5f);tray.lineTo(5f,19f);tray.lineTo(19f,19f);tray.lineTo(19f,15.5f);canvas.drawPath(tray,paint);
        } else if(name.equals("menu")){
            // 汉堡折叠菜单（三条圆角横线）
            canvas.drawLine(4f,6.5f,20f,6.5f,paint);
            canvas.drawLine(4f,12f,20f,12f,paint);
            canvas.drawLine(4f,17.5f,20f,17.5f,paint);
        } else if(name.equals("settings")){
            // 极简齿轮设置图标
            canvas.drawCircle(12f,12f,3.2f,paint);
            canvas.drawCircle(12f,12f,7.2f,paint);
            for(int i=0;i<8;i++){
                double rad=Math.toRadians(i*45);
                float x1=(float)(12f+7.3f*Math.cos(rad)),y1=(float)(12f+7.3f*Math.sin(rad));
                float x2=(float)(12f+9.5f*Math.cos(rad)),y2=(float)(12f+9.5f*Math.sin(rad));
                canvas.drawLine(x1,y1,x2,y2,paint);
            }
        } else if(name.equals("download")||name.equals("offline")){
            // 离线缓存（云/圆框内向下箭头）
            canvas.drawRoundRect(3.5f,4f,20.5f,20f,4f,4f,paint);
            canvas.drawLine(12f,7.5f,12f,15.2f,paint);
            canvas.drawLine(8.6f,12.2f,12f,15.6f,paint);
            canvas.drawLine(15.4f,12.2f,12f,15.6f,paint);
        } else {
            // my / user
            canvas.drawCircle(12,7.5f,3.8f,paint);canvas.drawArc(4.5f,13.5f,19.5f,25.5f,180,180,false,paint);
        }
        canvas.restore();
    }
    private static boolean solid(String name){return name.equals("play")||name.equals("pause")||name.equals("next")||name.equals("prev")||name.equals("more");}
    @Override public int getIntrinsicWidth(){return size;}@Override public int getIntrinsicHeight(){return size;}@Override public void setAlpha(int alpha){paint.setAlpha(alpha);}@Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
