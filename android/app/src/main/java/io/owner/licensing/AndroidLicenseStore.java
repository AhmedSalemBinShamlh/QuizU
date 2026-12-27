package io.owner.licensing;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.security.keystore.*;
import android.util.AtomicFile;
import java.io.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.*;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;
import static io.owner.licensing.OwnerLicense.Status;

/** V2 only. No device identifiers or wall clock. Separate from all legacy state. */
public final class AndroidLicenseStore {
    private static final Object LOCK=new Object();
    private static final String EPOCH="offline-v2-session";
    private static final String ALIAS="viewer-install-v2";
    private final Context app;
    private final AtomicFile file;
    private final RSAPublicKey owner;
    private final String product;

    public AndroidLicenseStore(Context context,RSAPublicKey pin) {
        app=context.getApplicationContext();
        product=app.getPackageName();
        owner=pin;
        file=new AtomicFile(new File(app.getNoBackupFilesDir(),"owner-license-v2.json"));
    }
    private static String hash(byte[] raw) throws Exception {
        StringBuilder result=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(raw))
            result.append(String.format(Locale.ROOT,"%02X",b & 255));
        return result.toString();
    }
    private static byte[] sign(PrivateKey key,byte[] bytes) throws Exception {
        Signature s=Signature.getInstance("SHA256withECDSA");
        s.initSign(key); s.update(bytes); return s.sign();
    }
    private static void prove(PublicKey pub,byte[] bytes,byte[] sig) throws Exception {
        Signature s=Signature.getInstance("SHA256withECDSA");
        s.initVerify(pub); s.update(bytes);
        if(!s.verify(sig)) throw new SignatureException();
    }
    private void save(JSONObject data) throws Exception {
        FileOutputStream out=file.startWrite();
        try { out.write(data.toString().getBytes(UTF_8)); file.finishWrite(out); }
        catch(Exception e){file.failWrite(out);throw e;}
    }
    private final class Session {
        final String device,nonce;
        final long now,start;
        final JSONObject data;
        final boolean hardware;
        final PrivateKey key;
        final String anchor;
        Session() throws Exception { this(false); }
        Session(boolean renew) throws Exception {
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if(!ks.containsAlias(ALIAS)){
                KeyPairGenerator gen=KeyPairGenerator.getInstance("EC","AndroidKeyStore");
                gen.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256).build());
                gen.generateKeyPair();
            }
            key=(PrivateKey)ks.getKey(ALIAS,null);
            if(key.getEncoded()!=null)throw new InvalidKeyException();
            PublicKey pub=ks.getCertificate(ALIAS).getPublicKey();
            byte[] challenge=new byte[32];
            new SecureRandom().nextBytes(challenge);
            prove(pub,challenge,sign(key,challenge));
            hardware=KeyFactory.getInstance("EC","AndroidKeyStore").getKeySpec(key,KeyInfo.class).isInsideSecureHardware();
            device=hash(pub.getEncoded());
            int boot=Settings.Global.getInt(app.getContentResolver(),Settings.Global.BOOT_COUNT);
            if(boot<0)throw new IOException();
            now=SystemClock.elapsedRealtime();
            JSONObject stored=null;
            if(!renew && file.getBaseFile().exists() && ks.containsAlias(EPOCH)) {
                try {
                    JSONObject envelope=new JSONObject(new String(file.readFully(),UTF_8));
                    byte[] raw=Base64.getDecoder().decode(envelope.getString("body"));
                    prove(pub,raw,Base64.getDecoder().decode(envelope.getString("sig")));
                    JSONObject parsed=new JSONObject(new String(raw,UTF_8));
                    if(parsed.getInt("boot")==boot && parsed.getLong("high")<=now &&
                       parsed.getString("epoch").equals(hash(ks.getCertificate(EPOCH).getPublicKey().getEncoded())))
                        stored=parsed;
                } catch(GeneralSecurityException|IllegalArgumentException|org.json.JSONException invalid) {
                    // Replaced key or corrupt envelope. Require a new owner response.
                }
            }
            if(stored==null) {
                // Replace only our session marker. Old file snapshots cannot restore a retired session.
                KeyPairGenerator marker=KeyPairGenerator.getInstance("EC","AndroidKeyStore");
                marker.initialize(new KeyGenParameterSpec.Builder(EPOCH,KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256).build());
                String epoch=hash(marker.generateKeyPair().getPublic().getEncoded());
                stored=new JSONObject().put("boot",boot).put("start",now).put("epoch",epoch)
                    .put("random",UUID.randomUUID().toString()).put("token","");
            }
            data=stored;
            start=data.getLong("start");
            anchor=product+":"+device+":"+boot+":"+start+":"+data.getString("random");
            nonce=hash(anchor.getBytes(UTF_8));
            if(!data.has("high")) persist();
        }
        void persist() throws Exception {
            byte[] raw=data.put("high",now).toString().getBytes(UTF_8);
            save(new JSONObject().put("body",Base64.getEncoder().encodeToString(raw))
                .put("sig",Base64.getEncoder().encodeToString(sign(key,raw))));
        }
    }
    public String activationRequest() throws Exception {
        synchronized(LOCK){
            Session s=new Session();
            // Issue a fresh request after expiry or an abandoned initial exchange.
            String saved=s.data.getString("token");
            if ((!saved.isEmpty() && OwnerLicense.verify(saved,owner,product,s.device,s.nonce,s.now-s.start)==Status.EXPIRED)
                || (saved.isEmpty() && s.now-s.start>900000L)) s=new Session(true);
            return "V2:"+product+":"+s.device+":"+s.nonce;
        }
    }
    public boolean hardware() throws Exception {synchronized(LOCK){return new Session().hardware;}}
    public Status status(){return evaluate(null);}
    public Status activate(String token){return token==null?Status.INVALID:evaluate(token);}
    private Status evaluate(String candidate){
        synchronized(LOCK){
            try {
                Session s=new Session();
                String token=candidate==null?s.data.getString("token"):candidate;
                Status result=OwnerLicense.verify(token,owner,product,s.device,s.nonce,s.now-s.start);
                if(candidate!=null && result==Status.VALID)s.data.put("token",candidate);
                s.persist();
                return result;
            }catch(Exception e){return Status.STORAGE_ERROR;}
        }
    }
}
