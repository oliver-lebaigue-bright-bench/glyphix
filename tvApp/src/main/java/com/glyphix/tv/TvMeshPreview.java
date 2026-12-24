package com.glyphix.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.glyphix.app.logic.worlds.WorldMotion;

/** Dim, small-area, fixed-colour visual preview; no full-screen pulse or output. */
final class TvMeshPreview extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private WorldMotion.Frame frame;
    TvMeshPreview(Context context){
        super(context);
        setContentDescription("Eight bounded visual levels from a paired host");
        setFocusable(false);
    }
    void setFrame(WorldMotion.Frame newFrame){frame=newFrame;invalidate();}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float w=getWidth(),h=getHeight(),density=getResources().getDisplayMetrics().density;
        if(w<=0||h<=0)return;
        paint.setStyle(Paint.Style.FILL);paint.setColor(Color.rgb(20,25,33));
        canvas.drawRoundRect(new RectF(0,0,w,h),12*density,12*density,paint);
        float spacing=w*.095f,barWidth=spacing*.48f,left=w/2-3.5f*spacing,baseline=h*.60f;
        paint.setStrokeWidth(density);paint.setColor(Color.rgb(37,49,58));
        for(int i=0;i<5;i++){
            float y=h*(.20f+i*.15f);canvas.drawLine(w*.10f,y,w*.90f,y,paint);
        }
        for(int i=0;i<8;i++){
            float x=left+i*spacing;
            // Each changing bar is no taller than ~12% of the preview's height.
            // All palette values stay fixed, so amplitude cannot control brightness or colour.
            float band=frame==null?0:frame.band(i);
            float extent=h*(.022f+band*.45f);
            paint.setColor(Color.rgb(74,103,109));
            canvas.drawRoundRect(new RectF(x-barWidth/2,baseline-extent,x+barWidth/2,baseline),3*density,3*density,paint);
            paint.setColor(Color.rgb(95,111,122));paint.setTextSize(12*density);paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(Integer.toString(i+1),x,baseline+h*.12f,paint);
        }
    }
}
