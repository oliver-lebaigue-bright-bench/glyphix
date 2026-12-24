package com.glyphix.tv;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.glyphix.app.logic.mesh.MeshViewerController;
import com.glyphix.app.logic.worlds.WorldEnvelope;
import com.glyphix.app.logic.worlds.WorldMotion;

/**
 * An explicitly paired, screen-only TV preview. This activity has no microphone,
 * playback capture, background service, physical light or external endpoint.
 * Only normalized authenticated envelope data is read from the existing mesh viewer.
 */
public final class TvMeshActivity extends Activity {
    private static final int INK=Color.rgb(13,15,22), WHITE=Color.rgb(244,245,250);
    private static final int MUTED=Color.rgb(175,183,203), ACCENT=Color.rgb(180,246,105);
    private final MeshViewerController viewer=new MeshViewerController();
    private final WorldMotion motion=new WorldMotion();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private boolean resumed, reduceMotion=true;
    private EditText code;
    private Button pair,disconnect,motionButton;
    private TextView status,caption;
    private TvMeshPreview preview;

    private final Runnable tick=new Runnable() {
        @Override public void run() {
            if(!resumed)return;
            render();
            handler.postDelayed(this,WorldMotion.MIN_INTERVAL_MS);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        // Keep private invitations off screenshots, recent-task previews and autofill.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_FULLSCREEN);
        buildPage();
    }
    private int dp(float px){return Math.round(px*getResources().getDisplayMetrics().density);}
    private TextView text(String value,float size,int colour) {
        TextView view=new TextView(this);view.setText(value);view.setTextSize(size);view.setTextColor(colour);
        view.setLineSpacing(dp(2),1.05f);return view;
    }
    private GradientDrawable rounded(int fill,int outline) {
        GradientDrawable shape=new GradientDrawable();shape.setColor(fill);shape.setCornerRadius(dp(10));
        if(outline!=0)shape.setStroke(dp(2),outline);return shape;
    }
    private Button button(String title,Runnable action) {
        Button b=new Button(this);b.setId(View.generateViewId());b.setAllCaps(false);b.setText(title);b.setTextSize(17);
        b.setMinHeight(dp(44));b.setFocusable(true);b.setPadding(dp(18),dp(8),dp(18),dp(8));
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{android.R.attr.state_focused},{}},
                new int[]{Color.rgb(105,112,130),INK,WHITE}));
        StateListDrawable bg=new StateListDrawable();
        bg.addState(new int[]{-android.R.attr.state_enabled},rounded(Color.rgb(26,29,40),0));
        bg.addState(new int[]{android.R.attr.state_focused},rounded(ACCENT,WHITE));
        bg.addState(new int[]{},rounded(Color.rgb(34,39,54),Color.rgb(55,64,83)));
        b.setBackground(bg);b.setOnClickListener(v->action.run());return b;
    }
    private void add(LinearLayout parent,View view) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(8);parent.addView(view,lp);
    }
    private void buildPage() {
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(INK);
        root.setPadding(dp(38),dp(22),dp(38),dp(24));
        TextView brand=text("GLYPHIX  /  TV    ·    LIVE MESH",14,ACCENT);
        brand.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);root.addView(brand);
        TextView title=text("A shared visual space.",30,WHITE);title.setTypeface(null,Typeface.BOLD);add(root,title);
        LinearLayout columns=new LinearLayout(this);columns.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(columns,new LinearLayout.LayoutParams(-1,0,1));

        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setClipToPadding(false);
        LinearLayout controls=new LinearLayout(this);controls.setOrientation(LinearLayout.VERTICAL);controls.setPadding(0,0,dp(22),dp(10));
        scroll.addView(controls);columns.addView(scroll,new LinearLayout.LayoutParams(0,-1,1.05f));

        add(controls,text("Pair one trusted host on your local network. Enter a fresh private invitation. Your TV receives visual levels, never recordings.",15,MUTED));
        code=new EditText(this);
        code.setId(View.generateViewId());code.setSingleLine(true);code.setTextSize(17);code.setTextColor(WHITE);
        code.setHintTextColor(MUTED);code.setHint("Private pairing code");code.setContentDescription("Private pairing code");
        code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setTransformationMethod(PasswordTransformationMethod.getInstance());
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(180)});
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        code.setSaveEnabled(false);code.setSaveFromParentEnabled(false);
        code.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        code.setPadding(dp(14),dp(13),dp(14),dp(13));
        StateListDrawable inputBg=new StateListDrawable();
        inputBg.addState(new int[]{android.R.attr.state_focused},rounded(Color.rgb(34,39,54),ACCENT));
        inputBg.addState(new int[]{},rounded(Color.rgb(29,34,46),Color.rgb(55,64,83)));
        code.setBackground(inputBg);add(controls,code);
        pair=button("Pair & view",this::pairNow);add(controls,pair);
        disconnect=button("Disconnect",this::disconnectNow);add(controls,disconnect);
        motionButton=button("Enable gentle levels",this::toggleMotion);add(controls,motionButton);
        Button back=button("Back to TV menu",this::leave);add(controls,back);
        code.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){updateControls();}
            @Override public void afterTextChanged(Editable s){}
        });
        code.setOnEditorActionListener((view,action,event)->{
            if(action==EditorInfo.IME_ACTION_DONE && pair.isEnabled()){pairNow();return true;}return false;
        });
        code.setNextFocusDownId(pair.getId());pair.setNextFocusDownId(disconnect.getId());
        disconnect.setNextFocusDownId(motionButton.getId());motionButton.setNextFocusDownId(back.getId());

        LinearLayout right=new LinearLayout(this);right.setOrientation(LinearLayout.VERTICAL);right.setPadding(dp(12),0,0,dp(8));
        columns.addView(right,new LinearLayout.LayoutParams(0,-1,1f));
        status=text("NOT PAIRED",16,ACCENT);status.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);add(right,status);
        preview=new TvMeshPreview(this);
        LinearLayout.LayoutParams visualParams=new LinearLayout.LayoutParams(-1,0,1);visualParams.topMargin=dp(12);
        right.addView(preview,visualParams);
        caption=text("Still preview · no movement. Gentle levels are optional and limited. Keep the remote nearby and press Back to stop.",14,MUTED);
        caption.setGravity(Gravity.CENTER_HORIZONTAL);add(right,caption);
        setContentView(root);code.requestFocus();updateControls();render();
    }

    private boolean connecting(MeshViewerController.State state) {
        return state==MeshViewerController.State.CONNECTING||state==MeshViewerController.State.CALIBRATING;
    }
    private void updateControls() {
        if(code==null||pair==null||disconnect==null)return;
        MeshViewerController.State state=viewer.state();
        boolean busy=connecting(state)||state==MeshViewerController.State.CONNECTED;
        code.setEnabled(!busy);pair.setEnabled(resumed&&!busy&&code.length()>0);
        disconnect.setEnabled(busy);
        // D-pad must not jump to a disabled action. The next live control is always reachable.
        code.setNextFocusDownId(pair.isEnabled()?pair.getId():motionButton.getId());
        pair.setNextFocusDownId(disconnect.isEnabled()?disconnect.getId():motionButton.getId());
    }
    private void pairNow() {
        if(!resumed||!pair.isEnabled())return;
        String invitation=code.getText().toString().trim();
        boolean started=viewer.start(invitation);
        code.getText().clear();invitation=null;
        InputMethodManager input=(InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
        if(input!=null)input.hideSoftInputFromWindow(code.getWindowToken(),0);
        preview.setFrame(motion.reset());
        render();
        if(started)disconnect.requestFocus();else code.requestFocus();
    }
    private void clearSession() {
        viewer.stop();
        if(code!=null)code.getText().clear();
        if(preview!=null)preview.setFrame(motion.reset());
    }
    private void disconnectNow() {
        clearSession();render();code.requestFocus();
    }
    private void toggleMotion() {
        if(!ValueAnimator.areAnimatorsEnabled())return;
        reduceMotion=!reduceMotion;
        if(reduceMotion)preview.setFrame(motion.reset());
        render();
    }
    private void render() {
        if(preview==null)return;
        MeshViewerController.State state=viewer.state();
        boolean systemReduced=!ValueAnimator.areAnimatorsEnabled();
        boolean still=reduceMotion||systemReduced;
        WorldEnvelope values=state==MeshViewerController.State.CONNECTED?WorldEnvelope.mono(viewer.preview()):WorldEnvelope.silence();
        preview.setFrame(motion.update(values,SystemClock.elapsedRealtime(),still));
        String stateLabel;
        switch(state){
            case CONNECTING:stateLabel="CHECKING HOST IDENTITY";break;
            case CALIBRATING:stateLabel="SYNCHRONISING CLOCKS";break;
            case CONNECTED:stateLabel="PAIRED  ·  CENTRED VISUAL STREAM";break;
            case ERROR:stateLabel="PAIRING FAILED  ·  USE A NEW CODE";break;
            case DISCONNECTED:stateLabel="DISCONNECTED";break;
            default:stateLabel="NOT PAIRED";
        }
        if(!stateLabel.contentEquals(status.getText()))status.setText(stateLabel);
        motionButton.setEnabled(!systemReduced);
        motionButton.setText(systemReduced?"Still mode · system animation off":reduceMotion?"Enable gentle levels":"Enable still mode");
        caption.setText(still?"Still preview · no movement. Gentle levels are optional and limited. Press Back to stop.":
                "Gentle levels · bounded geometry, never flashes or captures audio. Press Back to stop.");
        updateControls();
    }
    private void leave(){clearSession();finish();}
    @Override public void onBackPressed(){leave();}
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if(event.getAction()==KeyEvent.ACTION_DOWN){
            int key=event.getKeyCode();
            if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE){leave();return true;}
            if(key==KeyEvent.KEYCODE_MEDIA_STOP||key==KeyEvent.KEYCODE_MEDIA_PAUSE){disconnectNow();return true;}
        }
        return super.dispatchKeyEvent(event);
    }
    @Override protected void onResume(){
        super.onResume();resumed=true;
        handler.removeCallbacksAndMessages(null);handler.post(tick);
    }
    @Override protected void onPause(){
        resumed=false;handler.removeCallbacksAndMessages(null);clearSession();super.onPause();
    }
    @Override protected void onDestroy(){
        handler.removeCallbacksAndMessages(null);viewer.close();motion.reset();super.onDestroy();
    }
}
