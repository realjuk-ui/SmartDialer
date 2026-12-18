package kr.smartdialer.app.ai;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import org.json.JSONObject;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
public final class SecretStore {
    private static final String ALIAS="smartdialer.chatgpt.credentials.v1";
    private static javax.crypto.SecretKey key() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(!store.containsAlias(ALIAS)) {
            KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            return g.generateKey();
        }
        return (javax.crypto.SecretKey)store.getKey(ALIAS,null);
    }
    private static AtomicFile file(Context c,String namespace) { if(!namespace.matches("[a-z0-9-]+"))throw new IllegalArgumentException("Invalid private store");return new AtomicFile(new File(c.getNoBackupFilesDir(),"chatgpt-"+namespace+".gcm")); }
    public static synchronized JSONObject load(Context c) throws Exception {return load(c,"credentials");}
    public static synchronized JSONObject load(Context c,String namespace) throws Exception {
        if(!file(c,namespace).getBaseFile().exists()) return new JSONObject();
        try(InputStream in=file(c,namespace).openRead()) {
            byte[] bytes=ChatGptHttp.readBytes(in,2*1024*1024);if(bytes.length<29) throw new IOException("저장된 비공개 정보가 손상됐습니다.");
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,bytes,0,12));
            return new JSONObject(new String(cipher.doFinal(bytes,12,bytes.length-12),StandardCharsets.UTF_8));
        }
    }
    public static synchronized void save(Context c,JSONObject value) throws Exception {save(c,"credentials",value);}
    public static synchronized void save(Context c,String namespace,JSONObject value) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
        byte[] encrypted=cipher.doFinal(value.toString().getBytes(StandardCharsets.UTF_8));
        AtomicFile f=file(c,namespace);FileOutputStream out=f.startWrite();
        try { out.write(cipher.getIV());out.write(encrypted);f.finishWrite(out); }
        catch(Exception e) { f.failWrite(out);throw e; }
    }
}

