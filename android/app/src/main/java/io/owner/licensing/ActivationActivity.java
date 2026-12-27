package io.owner.licensing;

import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.widget.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Exported launcher always verifies locally before opening the non-exported Flutter activity. */
public final class ActivationActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean destroyed;
    private TextView request,status;
    private EditText token;
    private Button submit,copy;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(32,32,32,32);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.addView(content);setContentView(scroll);
        content.addView(label("Activate QuizU",26));
        content.addView(label("Copy the request to the owner and enter the signed activation code. Your existing data is preserved.",16));
        request=label("Preparing activation request…",14);
        request.setTextIsSelectable(true);
        request.setTextDirection(View.TEXT_DIRECTION_LTR);
        content.addView(request);
        copy=new Button(this);copy.setText("Copy activation request");copy.setEnabled(false);content.addView(copy);
        token=new EditText(this);token.setHint("Signed activation code");token.setTextDirection(View.TEXT_DIRECTION_LTR);
        token.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        token.setMaxLines(5);token.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8192)});
        token.setSaveEnabled(false);token.setTag("license-input");content.addView(token);
        submit=new Button(this);submit.setText("Activate / renew");submit.setEnabled(false);submit.setTag("license-submit");content.addView(submit);
        status=label("Checking license…",15);status.setTag("license-status");content.addView(status);
        copy.setOnClickListener(v->((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Activation request",request.getText())));
        submit.setOnClickListener(v->{
            String candidate=token.getText().toString();submit.setEnabled(false);
            worker.execute(()->{
                OwnerLicense.Status result;
                try{result=LicenseAccess.store(this).activate(candidate);}catch(Exception e){result=OwnerLicense.Status.STORAGE_ERROR;}
                final OwnerLicense.Status verified=result;
                runOnUiThread(()->{
                    if(destroyed||isFinishing())return;
                    token.setText("");
                    status.setText(message(verified));submit.setEnabled(true);
                    if(verified==OwnerLicense.Status.VALID)enter();
                });
            });
        });
        worker.execute(()->{
            try{
                AndroidLicenseStore store=LicenseAccess.store(this);
                String id=store.activationRequest();OwnerLicense.Status s=store.status();
                runOnUiThread(()->{
                    if(destroyed||isFinishing())return;
                    if(s==OwnerLicense.Status.VALID){enter();return;}
                    request.setText(id);copy.setEnabled(true);submit.setEnabled(true);status.setText(message(s));
                });
            }catch(Exception e){runOnUiThread(()->{if(!destroyed)status.setText(message(OwnerLicense.Status.STORAGE_ERROR));});}
        });
    }
    private TextView label(String value,int size){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setPadding(0,12,0,12);return v;}
    private void enter(){
        if(!LicenseAccess.valid(this)){status.setText("License unavailable");return;}
        startActivity(new Intent().setClassName(getPackageName(),"com.ahmedsalembinshamlh.quizu.MainActivity"));finish();
    }
    private String message(OwnerLicense.Status s){
        switch(s){
            case EXPIRED:return "License expired. Reopen to obtain a fresh request.";
            case WRONG_APP:return "This code is for another application.";
            case WRONG_INSTALL:return "This code is for another installation.";
            case STORAGE_ERROR:return "Licensing state unavailable. Contact the owner.";
            case NOT_ACTIVATED:return "Activation required.";
            default:return "Invalid activation code.";
        }
    }
    @Override protected void onDestroy(){destroyed=true;worker.shutdownNow();super.onDestroy();}
}
