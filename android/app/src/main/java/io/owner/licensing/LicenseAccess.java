package io.owner.licensing;

import android.app.Activity;
import android.content.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** The only trusted pin is the signed app asset; absent or corrupt key fails closed. */
public final class LicenseAccess {
    private LicenseAccess() {}
    public static AndroidLicenseStore store(Context context) throws Exception {
        if (!"com.ahmedsalembinshamlh.quizu".equals(context.getPackageName())) throw new SecurityException();
        try (InputStream in=context.getAssets().open("owner-license-public.pem")) {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] buffer=new byte[1024];
            for(int n;(n=in.read(buffer))!=-1;){
                if(bytes.size()+n>8192)throw new IOException("Invalid owner pin");
                bytes.write(buffer,0,n);
            }
            return new AndroidLicenseStore(context,OwnerLicense.readPublicKey(new String(bytes.toByteArray(),StandardCharsets.US_ASCII)));
        }
    }
    public static boolean valid(Context context) {
        try {return store(context).status()==OwnerLicense.Status.VALID;}
        catch(Exception e) {return false;}
    }
    public static void lock(Activity activity) {
        if(activity.isFinishing()) return;
        activity.startActivity(new Intent(activity,ActivationActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        activity.finish();
    }
}
