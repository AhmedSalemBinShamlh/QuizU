package io.owner.licensing;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/** Debug-only instrumentation. No private key, raw token or production fixture is embedded. */
public final class Probe extends Instrumentation {
    private Bundle args;
    private String stage="initial";
    @Override public void onCreate(Bundle extras){args=extras;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            Context target=getTargetContext();
            check("com.ahmedsalembinshamlh.quizu".equals(target.getPackageName()));
            AndroidLicenseStore store=LicenseAccess.store(target);
            String phase=args.getString("phase","status");
            stage=phase;
            if("request".equals(phase)){
                File file=new File(target.getFilesDir(),"activation-proof-preserved");
                try(FileOutputStream stream=new FileOutputStream(file)){stream.write("synthetic record".getBytes(StandardCharsets.UTF_8));}
                result.putString("request",store.activationRequest());
                result.putString("status",store.status().name());
            }else if("candidate".equals(phase)){
                result.putString("activation",store.activate(args.getString("token")).name());
                result.putString("status",store.status().name());
            }else if("ui".equals(phase)){
                String expected=args.getString("expected");
                ActivityMonitor monitor=addMonitor("com.ahmedsalembinshamlh.quizu.MainActivity",null,false);
                Activity gate=startActivitySync(new Intent(target,ActivationActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
                AtomicReference<String> progress=new AtomicReference<>("waiting");
                for(int i=0;i<200;i++){
                    runOnMainSync(()->{
                        Button submit=gate.getWindow().getDecorView().findViewWithTag("license-submit");
                        if(submit==null||!submit.isEnabled())return;
                        if(progress.get().equals("waiting")){
                            EditText input=gate.getWindow().getDecorView().findViewWithTag("license-input");
                            input.setText(args.getString("token"));
                            progress.set("submitted");submit.performClick();
                        }else if(progress.get().equals("submitted")){
                            TextView text=gate.getWindow().getDecorView().findViewWithTag("license-status");
                            if(expected.equals(text.getText().toString()))progress.set("rejected");
                        }
                    });
                    if(expected.equals("VALID")&&monitor.getHits()>0){progress.set("opened");break;}
                    if(progress.get().equals("rejected"))break;
                    Thread.sleep(100);
                }
                stage="ui-"+progress.get();
                check(expected.equals("VALID")?progress.get().equals("opened"):progress.get().equals("rejected")&&monitor.getHits()==0);
                result.putString("status",store.status().name());
            }else if("preserved".equals(phase)){
                File file=new File(target.getFilesDir(),"activation-proof-preserved");
                try(FileInputStream input=new FileInputStream(file)){
                    byte[] bytes=new byte[16];int n=input.read(bytes);
                    check(n==16&&"synthetic record".equals(new String(bytes,StandardCharsets.UTF_8)));
                }
                result.putString("status",store.status().name());
            }else result.putString("status",store.status().name());
            result.putString("proof","passed");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable error){
            result.putString("proof","failed-"+stage.replaceAll("[^A-Za-z0-9_-]",""));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
    private static void check(boolean value){if(!value)throw new AssertionError();}
}
