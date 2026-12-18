package kr.smartdialer.app.ai;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

/** Mock official HTTPS services, but use the real Android OAuth loopback listener. */
@RunWith(AndroidJUnit4.class)
public class AuthConnectionTest {
    private final android.app.Instrumentation i=InstrumentationRegistry.getInstrumentation();
    private Context c(){return i.getTargetContext();}
    private JSONObject secrets;private final Map<String,Map<String,?>> prefs=new HashMap<>();
    private kr.smartdialer.app.FeaturesActivity activity;private KeyPair pair;private final AtomicReference<Uri> browser=new AtomicReference<>();
    private final AtomicReference<String> exchange=new AtomicReference<>();private String nonceOverride;private String scopes="openid email offline_access resource.invoke chatgpt.tokens.use.direct";
    private static final String CLIENT="oaiapp_test_registration";
    @Before public void before()throws Exception{
        secrets=new JSONObject(SecretStore.load(c()).toString());
        for(String name:new String[]{"chatgpt_connection","model_context"})prefs.put(name,new HashMap<>(c().getSharedPreferences(name,0).getAll()));
        SecretStore.save(c(),new JSONObject());c().getSharedPreferences("chatgpt_connection",0).edit().clear().putString("ai_provider","openai").commit();c().getSharedPreferences("model_context",0).edit().clear().commit();
        KeyPairGenerator g=KeyPairGenerator.getInstance("RSA");g.initialize(2048);pair=g.generateKeyPair();
        ChatGptAuth.testBrowser((a,uri)->browser.set(uri));ChatGptHttp.testTransport(this::authResponse);
    }
    @After public void after()throws Exception{
        ChatGptAuth.cancelLogin();waitLogin();ChatGptAuth.testBrowser(null);ChatGptHttp.testTransport(null);
        if(activity!=null)i.runOnMainSync(activity::finish);
        SecretStore.save(c(),secrets);
        for(Map.Entry<String,Map<String,?>> store:prefs.entrySet()){SharedPreferences.Editor e=c().getSharedPreferences(store.getKey(),0).edit().clear();for(Map.Entry<String,?> entry:store.getValue().entrySet()){Object v=entry.getValue();if(v instanceof String)e.putString(entry.getKey(),(String)v);else if(v instanceof Integer)e.putInt(entry.getKey(),(Integer)v);else if(v instanceof Long)e.putLong(entry.getKey(),(Long)v);else if(v instanceof Boolean)e.putBoolean(entry.getKey(),(Boolean)v);else if(v instanceof Float)e.putFloat(entry.getKey(),(Float)v);}e.commit();}
    }
    private void start(String client)throws Exception{
        if(activity==null)activity=(kr.smartdialer.app.FeaturesActivity)i.startActivitySync(new Intent(c(),kr.smartdialer.app.FeaturesActivity.class).putExtra("section","auth_test").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        browser.set(null);i.runOnMainSync(()->ChatGptAuth.login(activity,client,v->{}));long end=SystemClock.uptimeMillis()+5000;while(browser.get()==null&&ChatGptAuth.loginPending()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20);assertNotNull(ChatGptAuth.loginStatus(),browser.get());
    }
    private void waitLogin()throws Exception{long end=SystemClock.uptimeMillis()+10000;while(ChatGptAuth.loginPending()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20);assertFalse("Login did not finish",ChatGptAuth.loginPending());}
    private String callback(String query)throws Exception{Uri redirect=Uri.parse(browser.get().getQueryParameter("redirect_uri"));try(Socket socket=new Socket("127.0.0.1",redirect.getPort())){socket.setSoTimeout(5000);socket.getOutputStream().write(("GET /auth/callback?"+query+" HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n").getBytes(StandardCharsets.UTF_8));return new String(ChatGptHttp.readBytes(socket.getInputStream(),1024*1024),StandardCharsets.UTF_8);}}
    private String complete()throws Exception{String response=callback("state="+browser.get().getQueryParameter("state")+"&code=fixture-code&client_id="+CLIENT);assertTrue(response.contains("200 OK"));waitLogin();return response;}
    private static String b64(byte[] bytes){return Base64.encodeToString(bytes,Base64.URL_SAFE|Base64.NO_PADDING|Base64.NO_WRAP);}
    private String jwt(String client,String nonce)throws Exception{
        String header=b64("{\"alg\":\"RS256\",\"kid\":\"fixture-key\"}".getBytes(StandardCharsets.UTF_8));
        JSONObject claims=new JSONObject().put("iss","https://auth.openai.com").put("aud",client).put("sub","verified-subject").put("email","test@example.invalid").put("exp",System.currentTimeMillis()/1000+3600);if(nonce!=null)claims.put("nonce",nonce);
        String body=header+"."+b64(claims.toString().getBytes(StandardCharsets.UTF_8));Signature sign=Signature.getInstance("SHA256withRSA");sign.initSign(pair.getPrivate());sign.update(body.getBytes(StandardCharsets.US_ASCII));return body+"."+b64(sign.sign());
    }
    private HttpURLConnection authResponse(URL url)throws Exception{
        String path=url.getPath();if(path.endsWith("openid-configuration"))return response(url,200,"{\"jwks_uri\":\"https://auth.openai.com/jwks\"}",new ByteArrayOutputStream());
        if(path.equals("/jwks")){RSAPublicKey key=(RSAPublicKey)pair.getPublic();return response(url,200,new JSONObject().put("keys",new JSONArray().put(new JSONObject().put("kid","fixture-key").put("kty","RSA").put("n",b64(key.getModulus().toByteArray())).put("e",b64(key.getPublicExponent().toByteArray())))).toString(),new ByteArrayOutputStream());}
        if(path.endsWith("/oauth/token")){ByteArrayOutputStream body=new ByteArrayOutputStream();JSONObject token=new JSONObject().put("access_token","fixture-access").put("refresh_token","fixture-refresh").put("scope",scopes).put("expires_in",3600).put("id_token",jwt(CLIENT,nonceOverride==null?browser.get().getQueryParameter("nonce"):nonceOverride));return new HttpURLConnection(url){public void disconnect(){exchange.set(body.toString(StandardCharsets.UTF_8));}public boolean usingProxy(){return false;}public void connect(){}public int getResponseCode(){return 200;}public OutputStream getOutputStream(){return body;}public InputStream getInputStream(){return new ByteArrayInputStream(token.toString().getBytes(StandardCharsets.UTF_8));}};}
        throw new AssertionError("Unexpected official path: "+path);
    }
    static HttpURLConnection response(URL url,int code,String payload,ByteArrayOutputStream body){return new HttpURLConnection(url){public void disconnect(){}public boolean usingProxy(){return false;}public void connect(){}public int getResponseCode(){return code;}public String getContentType(){return "application/json";}public OutputStream getOutputStream(){return body;}public InputStream getInputStream(){return new ByteArrayInputStream(payload.getBytes(StandardCharsets.UTF_8));}public InputStream getErrorStream(){return getInputStream();}};}
    private void account(String id,String token,long expires)throws Exception{JSONObject all=SecretStore.load(c()),accounts=all.optJSONObject("accounts");if(accounts==null)accounts=new JSONObject();accounts.put(id,new JSONObject().put("access_token",token).put("refresh_token","old-refresh").put("expires_at",expires).put("sub","verified-subject").put("scope",scopes).put("email","test@example.invalid"));all.put("accounts",accounts).put("active",id);SecretStore.save(c(),all);}
    @Test public void loginUsesPkceSignedIdentityAndIgnoresUnrelatedCallbacks()throws Exception{
        start(null);Uri url=browser.get();assertEquals("dynamic_agent_client",url.getQueryParameter("client_id"));assertEquals("Smart Dialer",url.getQueryParameter("agent_name_hint"));assertEquals("S256",url.getQueryParameter("code_challenge_method"));
        String invalid=callback("state=wrong&code=bad");assertTrue(invalid.contains("400 Bad Request"));assertFalse(invalid.contains("완료되었습니다."));assertTrue(ChatGptAuth.loginPending());String completion=complete();assertTrue(completion.contains("<dialog open"));assertTrue(completion.contains("완료되었습니다."));assertTrue(completion.contains(">확인</a>"));assertTrue(completion.contains(AuthCompletion.RETURN_INTENT));assertFalse(completion.contains("fixture-access"));assertFalse(completion.contains("fixture-code"));assertFalse(completion.contains("노트플로우로 돌아가 연결 결과를 확인하세요"));
        JSONObject all=SecretStore.load(c());assertEquals(CLIENT,all.getString("active"));JSONObject saved=all.getJSONObject("accounts").getJSONObject(CLIENT);assertEquals("verified-subject",saved.getString("sub"));assertEquals("fixture-access",ChatGptAuth.accessToken(c()));
        Uri form=Uri.parse("https://fixture.invalid/?"+exchange.get());assertEquals(url.getQueryParameter("redirect_uri"),form.getQueryParameter("redirect_uri"));assertEquals(url.getQueryParameter("code_challenge"),b64(MessageDigest.getInstance("SHA-256").digest(form.getQueryParameter("code_verifier").getBytes(StandardCharsets.US_ASCII))));assertEquals(CLIENT,form.getQueryParameter("client_id"));
    }
    @Test public void reauthorizationUsesSavedRegistrationAndIdentityHints()throws Exception{
        account(CLIENT,"old",Long.MAX_VALUE);JSONObject all=SecretStore.load(c());all.getJSONObject("accounts").getJSONObject(CLIENT).put("id_token","retained-hint");SecretStore.save(c(),all);
        start(ChatGptAuth.savedClient(c()));assertEquals(CLIENT,browser.get().getQueryParameter("client_id"));assertNull(browser.get().getQueryParameter("agent_name_hint"));assertEquals("retained-hint",browser.get().getQueryParameter("id_token_hint"));assertEquals("test@example.invalid",browser.get().getQueryParameter("login_hint"));complete();
    }
    @Test public void invalidNonceDoesNotReplaceActiveCredentials()throws Exception{
        account(CLIENT,"working-token",Long.MAX_VALUE);String before=SecretStore.load(c()).toString();nonceOverride="wrong";start(null);String page=complete();assertTrue(page.contains("로그인을 완료하지 못했습니다."));assertFalse(page.contains("완료되었습니다."));assertEquals(before,SecretStore.load(c()).toString());assertTrue(ChatGptAuth.loginStatus().contains("검증 실패"));
    }
    @Test public void missingPermissionKeepsIdentityAndReauthorizationRequestsConsent()throws Exception{
        scopes="openid email offline_access";start(null);String page=complete();assertTrue(page.contains("사용 권한 승인이 필요합니다."));assertFalse(page.contains("ChatGPT 연결이 완료되었습니다."));assertEquals(CLIENT,SecretStore.load(c()).getString("active"));try{ChatGptAuth.accessToken(c());fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("권한"));}
        start(CLIENT);assertEquals("consent",browser.get().getQueryParameter("prompt"));ChatGptAuth.cancelLogin();waitLogin();
    }
    @Test public void cancelAndDuplicateLoginDoNotQueueOrBlockAiWorker()throws Exception{
        start(null);Uri first=browser.get();i.runOnMainSync(()->ChatGptAuth.login(activity,null,v->{}));assertEquals(first,browser.get());ChatGptAuth.cancelLogin();waitLogin();assertTrue(ChatGptAuth.loginStatus().contains("취소"));start(null);assertNotEquals(first.getQueryParameter("state"),browser.get().getQueryParameter("state"));ChatGptAuth.cancelLogin();waitLogin();
    }
    @Test public void callbackRejectsWrongMethodsDuplicateStateAndForeignPaths(){
        assertNull(ChatGptAuth.callback("POST /auth/callback?state=s HTTP/1.1","s"));assertNull(ChatGptAuth.callback("GET /auth/callback?state=s&state=s HTTP/1.1","s"));assertNull(ChatGptAuth.callback("GET /favicon.ico?state=s HTTP/1.1","s"));assertNull(ChatGptAuth.callback("GET https://evil.invalid/auth/callback?state=s HTTP/1.1","s"));assertNotNull(ChatGptAuth.callback("GET /auth/callback?state=s&error=access_denied HTTP/1.1","s"));
    }
    @Test public void deniedCallbackKeepsExistingAccountAndEndsAttempt()throws Exception{
        account(CLIENT,"working-token",Long.MAX_VALUE);String before=SecretStore.load(c()).toString();start(CLIENT);assertTrue(callback("state="+browser.get().getQueryParameter("state")+"&error=access_denied").contains("200 OK"));waitLogin();assertEquals(before,SecretStore.load(c()).toString());assertNull(exchange.get());assertTrue(ChatGptAuth.loginStatus().contains("승인되지"));
    }
    @Test public void interruptedProcessMarkerGivesFreshLoginGuidance(){
        c().getSharedPreferences("chatgpt_connection",0).edit().putLong("chatgpt_login_started",1).commit();ChatGptAuth.recoverLogin(c());assertTrue(ChatGptAuth.loginStatus().contains("중단"));assertFalse(c().getSharedPreferences("chatgpt_connection",0).contains("chatgpt_login_started"));
    }
    @Test public void refreshRotatesTokensWithoutChangingRegisteredAccount()throws Exception{
        account(CLIENT,"expired",1);
        ChatGptHttp.testTransport(url->response(url,200,"{\"access_token\":\"new-access\",\"refresh_token\":\"new-refresh\",\"expires_in\":3600,\"scope\":\"chatgpt.tokens.use.direct\"}",new ByteArrayOutputStream()));
        assertEquals("new-access",ChatGptAuth.accessToken(c(),CLIENT));
        JSONObject all=SecretStore.load(c());assertEquals(CLIENT,all.getString("active"));
        assertEquals("new-refresh",all.getJSONObject("accounts").getJSONObject(CLIENT).getString("refresh_token"));
    }
    @Test public void transientRefreshFailurePreservesCredentials()throws Exception{
        account(CLIENT,"expired",1);String before=SecretStore.load(c()).toString();
        ChatGptHttp.testTransport(url->response(url,503,"{\"error\":\"temporarily_unavailable\"}",new ByteArrayOutputStream()));
        try{ChatGptAuth.accessToken(c(),CLIENT);fail();}catch(IOException expected){}
        assertEquals(before,SecretStore.load(c()).toString());
    }
    @Test public void invalidRefreshClearsOnlyTokensAndRetainsRegistration()throws Exception{
        account(CLIENT,"expired",1);
        ChatGptHttp.testTransport(url->response(url,400,"{\"error\":\"invalid_grant\"}",new ByteArrayOutputStream()));
        try{ChatGptAuth.accessToken(c(),CLIENT);fail();}catch(IOException expected){}
        JSONObject a=SecretStore.load(c()).getJSONObject("accounts").getJSONObject(CLIENT);
        assertEquals("verified-subject",a.getString("sub"));assertFalse(a.has("access_token"));assertFalse(a.has("refresh_token"));
    }
    @Test public void returnedDifferentIdentityDoesNotReplaceSelectedAccount()throws Exception{
        account(CLIENT,"working",Long.MAX_VALUE);JSONObject all=SecretStore.load(c());
        all.getJSONObject("accounts").getJSONObject(CLIENT).put("sub","different-subject");SecretStore.save(c(),all);
        String before=SecretStore.load(c()).toString();start(CLIENT);complete();assertEquals(before,SecretStore.load(c()).toString());
        assertTrue(ChatGptAuth.loginStatus().contains("다릅니다"));
    }
}
