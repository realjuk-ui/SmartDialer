package kr.smartdialer.app.ai;
import kr.smartdialer.app.BuildConfig;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.math.BigInteger;
import java.security.*;
import java.security.spec.RSAPublicKeySpec;
import java.util.*;
import java.util.concurrent.*;

public final class ChatGptAuth {
    static final class VerificationFailure extends IOException { VerificationFailure(String message){super(message);} }

    public interface Progress { void accept(String value); }
    private static final String AUTH="https://auth.openai.com",API="https://api.openai.com/v1";
    private static final ExecutorService AUTH_WORK=Executors.newSingleThreadExecutor();
    private static volatile LoginAttempt pending;
    private static volatile String loginMessage="";
    interface BrowserLauncher {void open(Activity activity,Uri uri)throws Exception;}
    private static volatile BrowserLauncher debugBrowser;
    static void testBrowser(BrowserLauncher browser){if(!BuildConfig.DEBUG)throw new SecurityException("테스트 브라우저는 디버그 앱에서만 허용됩니다.");debugBrowser=browser;}
    static final class LoginAttempt {
        volatile ServerSocket server;volatile Socket socket;volatile boolean cancelled;
        final long deadline=android.os.SystemClock.elapsedRealtime()+600000;
        void check()throws IOException{if(cancelled)throw new VerificationFailure("로그인을 취소했습니다.");if(android.os.SystemClock.elapsedRealtime()>=deadline)throw new SocketTimeoutException();}
        void close(){try{if(server!=null)server.close();}catch(IOException ignored){}try{if(socket!=null)socket.close();}catch(IOException ignored){}}
    }
    public record Authorization(String token,String account){}
    public record Model(String id,String label,long contextTokens,long inputTokens,long maxOutputTokens) { public Model(String id,String label){this(id,label,0,0,0);} public Model(String id,String label,long context,long output){this(id,label,context,0,output);} @Override public String toString(){return label;} }
    private static HttpURLConnection connect(String url) throws Exception {
        URL u=new URL(url);if(!"https".equals(u.getProtocol())) throw new VerificationFailure("HTTPS 연결만 허용됩니다.");
        HttpURLConnection con=ChatGptHttp.openOfficial(u);con.setInstanceFollowRedirects(false);
        con.setConnectTimeout(20000);con.setReadTimeout(30000);return con;
    }
    private static JSONObject json(String url,String method,String token,String type,String body) throws Exception {
        HttpURLConnection con=connect(url);
        try {
            con.setRequestMethod(method);if(token!=null) con.setRequestProperty("Authorization","Bearer "+token);
            if(body!=null) {
                byte[] bytes=body.getBytes(StandardCharsets.UTF_8);con.setDoOutput(true);con.setRequestProperty("Content-Type",type);
                con.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=con.getOutputStream()){out.write(bytes);}
            }
            int code=con.getResponseCode();InputStream in=code>=200&&code<300?con.getInputStream():con.getErrorStream();
            String text=in==null?"":ChatGptHttp.read(in,2*1024*1024);
            if(in!=null) in.close();if(code<200||code>=300) throw apiError(code,text);
            return text.isEmpty()?new JSONObject():new JSONObject(text);
        } finally { con.disconnect(); }
    }
    private static IOException apiError(int code,String response) {
        String reason="";
        try { Object e=new JSONObject(response).opt("error");reason=e instanceof JSONObject?((JSONObject)e).optString("code"):String.valueOf(e); }
        catch(Exception ignored) { }
        if(!reason.matches("[A-Za-z0-9_.-]{1,100}")) reason="";
        return new AuthFailure(code,reason);
    }
    static final class AuthFailure extends IOException {
        final int status;final String reason;
        AuthFailure(int status,String reason){super("OpenAI 연결 오류 HTTP "+status+(reason.isEmpty()?"":" ("+reason+")")+(status==401?" · 다시 로그인하거나 API 키를 확인하세요.":status==403?" · 계정·워크스페이스의 사용 권한을 확인하세요.":status==429?" · 사용량·한도 또는 잔액을 확인하세요.":""));this.status=status;this.reason=reason;}
        boolean expired(){return Arrays.asList("invalid_grant","invalid_refresh_token","token_expired","refresh_token_expired","refresh_token_invalidated","refresh_token_reused").contains(reason);}
    }
    private static String form(Map<String,String> map) throws Exception {
        StringBuilder b=new StringBuilder();for(Map.Entry<String,String> e:map.entrySet()) {
            if(b.length()>0)b.append('&');b.append(URLEncoder.encode(e.getKey(),"UTF-8")).append('=').append(URLEncoder.encode(e.getValue(),"UTF-8"));
        }return b.toString();
    }
    private static String random(){byte[] b=new byte[32];new SecureRandom().nextBytes(b);return b64(b);}
    private static String b64(byte[] b){return Base64.encodeToString(b,Base64.URL_SAFE|Base64.NO_PADDING|Base64.NO_WRAP);}
    private static byte[] decode(String b){return Base64.decode(b,Base64.URL_SAFE|Base64.NO_WRAP);}
    public static synchronized String host(Context c) {
        android.content.SharedPreferences p=c.getSharedPreferences("chatgpt_connection",0);String h=p.getString("host",null);
        if(h==null){h="urn:uuid:"+UUID.randomUUID();p.edit().putString("host",h).commit();}return h;
    }
    public static boolean loginPending(){return pending!=null;}
    public static String loginStatus(){return loginMessage;}
    public static synchronized void recoverLogin(Context c){android.content.SharedPreferences p=c.getSharedPreferences("chatgpt_connection",0);if(pending==null&&p.contains("chatgpt_login_started")){p.edit().remove("chatgpt_login_started").apply();loginMessage="앱이 종료되어 이전 로그인이 중단됐습니다. 다시 로그인하세요.";}}
    private static void loginStatus(Progress result,String message){loginMessage=message;result.accept(message);}
    public static String savedClient(Context c)throws Exception{JSONObject all=SecretStore.load(c),accounts=all.optJSONObject("accounts");String active=all.optString("active");return accounts!=null&&accounts.has(active)?active:null;}
    public static String connectionStatus(Context c)throws Exception{JSONObject all=SecretStore.load(c);String active=all.optString("active");JSONObject accounts=all.optJSONObject("accounts"),a=accounts==null?null:accounts.optJSONObject(active);if(a==null)return "ChatGPT 계정 로그인이 필요합니다.";return "ChatGPT · "+a.optString("email","저장된 계정")+(!hasPlanScope(a)?" · 사용 권한 승인 필요":a.optString("access_token").isEmpty()?" · 다시 로그인 필요":" · 계정 인증 저장됨")+"\n출력 길이는 ChatGPT 서버가 결정합니다.";}
    public static void login(Activity activity,String existingClient,Progress result) {
        Context c=activity.getApplicationContext();
        LoginAttempt attempt=new LoginAttempt();
        synchronized(ChatGptAuth.class){if(pending!=null){result.accept("로그인이 이미 진행 중입니다. 브라우저에서 완료하거나 취소하세요.");return;}pending=attempt;c.getSharedPreferences("chatgpt_connection",0).edit().putLong("chatgpt_login_started",System.currentTimeMillis()).apply();}
        try{AuthService.begin(c);}catch(RuntimeException e){synchronized(ChatGptAuth.class){pending=null;c.getSharedPreferences("chatgpt_connection",0).edit().remove("chatgpt_login_started").apply();}loginStatus(result,"로그인 준비 실패: "+ChatGptHttp.safeError(e));return;}
        loginStatus(result,"ChatGPT 로그인을 준비하고 있습니다…");
        AUTH_WORK.execute(()->{
            try(ServerSocket server=new ServerSocket(0,4,InetAddress.getByName("127.0.0.1"))) {
                attempt.server=server;attempt.check();server.setSoTimeout(1000);
                String state=random(),nonce=random(),verifier=random();String callback="http://127.0.0.1:"+server.getLocalPort()+"/auth/callback";
                String client=existingClient==null?"dynamic_agent_client":existingClient;
                Uri.Builder url=Uri.parse(AUTH+"/api/accounts/authorize").buildUpon()
                        .appendQueryParameter("client_id",client).appendQueryParameter("ext_agent_host_id",host(c))
                        .appendQueryParameter("response_type","code").appendQueryParameter("redirect_uri",callback)
                        .appendQueryParameter("scope","openid profile email offline_access resource.invoke chatgpt.tokens.use.direct")
                        .appendQueryParameter("resource",API).appendQueryParameter("state",state).appendQueryParameter("nonce",nonce)
                        .appendQueryParameter("code_challenge_method","S256")
                        .appendQueryParameter("code_challenge",b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))));
                JSONObject saved=SecretStore.load(c).optJSONObject("accounts");JSONObject old=existingClient==null||saved==null?null:saved.optJSONObject(existingClient);
                if(existingClient!=null&&old==null)throw new VerificationFailure("저장된 계정 등록 정보가 없습니다. 새 계정으로 로그인하세요.");
                if(old==null)url.appendQueryParameter("agent_name_hint","Smart Dialer");
                else {if(!old.optString("id_token").isEmpty())url.appendQueryParameter("id_token_hint",old.getString("id_token"));if(!old.optString("email").isEmpty())url.appendQueryParameter("login_hint",old.getString("email"));if(!hasPlanScope(old))url.appendQueryParameter("prompt","consent");}
                activity.runOnUiThread(()->{
                    try {if(!attempt.cancelled){BrowserLauncher browser=BuildConfig.DEBUG?debugBrowser:null;if(browser!=null)browser.open(activity,url.build());else activity.startActivity(new Intent(Intent.ACTION_VIEW,url.build()).addCategory(Intent.CATEGORY_BROWSABLE));loginStatus(result,"브라우저에서 ChatGPT 로그인과 사용 권한 승인을 완료하세요. 완료 후 앱으로 돌아오세요.");}}
                    catch(Exception e){cancelLogin();loginStatus(result,"기본 브라우저를 열 수 없습니다. 브라우저 설치·기본 앱 설정을 확인하고 다시 로그인하세요.");}
                });
                Uri returned=null;
                while(returned==null){attempt.check();try(Socket socket=server.accept()) {
                    attempt.socket=socket;socket.setSoTimeout(1000);
                    InputStream request=socket.getInputStream();Uri candidate=callback(readRequestLine(request,attempt),state);
                    int headerBytes=0;String header;do{header=readRequestLine(request,attempt);headerBytes+=header.length();if(headerBytes>32768)throw new VerificationFailure("인증 콜백 헤더가 너무 깁니다.");}while(!header.isEmpty());
                    boolean ok=candidate!=null;
                    String page="Invalid login callback.";
                    if(ok){
                        returned=candidate;
                        try{boolean granted=finishLogin(c,attempt,returned,existingClient,old,nonce,verifier,callback,result);page=AuthCompletion.page(true,granted);}
                        catch(Exception e){if(!attempt.cancelled)loginStatus(result,"로그인 연결 실패: "+ChatGptHttp.safeError(e));page=AuthCompletion.page(false,false);}
                    }
                    reply(socket,ok,page);
                } catch(SocketTimeoutException ignored){} catch(IllegalArgumentException ignored){} catch(IOException e){attempt.check();}finally{attempt.socket=null;}}
            }catch(Exception e){if(!attempt.cancelled)loginStatus(result,"로그인 연결 실패: "+(e instanceof SocketTimeoutException?"10분 대기 시간이 지났습니다. 다시 로그인하세요.":ChatGptHttp.safeError(e)));}
            finally{synchronized(ChatGptAuth.class){if(pending==attempt){pending=null;c.getSharedPreferences("chatgpt_connection",0).edit().remove("chatgpt_login_started").apply();}}attempt.close();AuthService.end(c);}
        });
    }
    private static void reply(Socket socket,boolean valid,String page)throws IOException{
        byte[] message=page.getBytes(StandardCharsets.UTF_8);OutputStream out=socket.getOutputStream();
        out.write(((valid?"HTTP/1.1 200 OK":"HTTP/1.1 400 Bad Request")+"\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nContent-Length: "+message.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.write(message);out.flush();
    }
    private static boolean finishLogin(Context c,LoginAttempt attempt,Uri returned,String existingClient,JSONObject old,String nonce,String verifier,String callback,Progress result)throws Exception{
                attempt.check();loginStatus(result,"ChatGPT 인증 정보를 확인하고 있습니다…");
                if(returned.getQueryParameter("error")!=null) throw new VerificationFailure("로그인이 취소됐거나 ChatGPT 사용 권한이 승인되지 않았습니다.");
                String issued=returned.getQueryParameter("client_id");
                if(existingClient!=null){if(issued!=null&&!issued.equals(existingClient))throw new VerificationFailure("로그인 계정 등록 정보가 일치하지 않습니다.");issued=existingClient;}
                if(issued==null||!issued.matches("[A-Za-z0-9_-]{1,200}")||issued.equals("dynamic_agent_client"))throw new VerificationFailure("앱 등록이 완료되지 않았습니다.");
                String code=returned.getQueryParameter("code");if(code==null||code.isEmpty())throw new VerificationFailure("인증 코드가 없습니다.");
                Map<String,String> fields=new LinkedHashMap<>();fields.put("grant_type","authorization_code");fields.put("client_id",issued);
                fields.put("code",code);fields.put("code_verifier",verifier);fields.put("redirect_uri",callback);fields.put("resource",API);
                JSONObject token=json(AUTH+"/api/accounts/oauth/token","POST",null,"application/x-www-form-urlencoded",form(fields));
                if(token.optString("access_token").isEmpty())throw new VerificationFailure("인증 서버가 액세스 토큰을 반환하지 않았습니다.");
                JSONObject identity=validateId(token.getString("id_token"),issued,nonce);
                if(old!=null&&!old.getString("sub").equals(identity.getString("sub")))throw new VerificationFailure("선택한 계정과 로그인한 계정이 다릅니다.");
                token.put("client_id",issued).put("sub",identity.getString("sub")).put("email",identity.optString("email","ChatGPT 계정"));
                token.put("expires_at",System.currentTimeMillis()+token.optLong("expires_in",3600)*1000);
                synchronized(ChatGptAuth.class){attempt.check();JSONObject all=SecretStore.load(c);JSONObject accounts=all.optJSONObject("accounts");if(accounts==null)accounts=new JSONObject();
                    accounts.put(issued,token);all.put("accounts",accounts).put("active",issued);SecretStore.save(c,all);}
                c.getSharedPreferences("chatgpt_connection",0).edit().remove("model").putString("revision",UUID.randomUUID().toString()).apply();
                loginStatus(result,hasPlanScope(token)?"ChatGPT 연결 완료. 모델 목록을 불러오세요.":"로그인은 완료됐지만 요약 요청 권한이 없습니다. 저장된 계정으로 다시 로그인해 ChatGPT 사용을 승인하세요.");
                return hasPlanScope(token);
    }
    static String readRequestLine(InputStream in,LoginAttempt attempt)throws IOException{ByteArrayOutputStream line=new ByteArrayOutputStream();long end=android.os.SystemClock.elapsedRealtime()+5000;while(line.size()<16384){attempt.check();if(android.os.SystemClock.elapsedRealtime()>end)throw new SocketTimeoutException();int b=in.read();if(b<0||b=='\n')return line.toString("UTF-8").trim();line.write(b);}throw new VerificationFailure("인증 콜백이 너무 깁니다.");}
    static Uri callback(String line,String state){try{String[] parts=line.split(" ");if(parts.length!=3||!"GET".equals(parts[0])||!parts[1].startsWith("/auth/callback?")||!parts[2].startsWith("HTTP/1."))return null;Uri uri=Uri.parse("http://127.0.0.1"+parts[1]);if(!"/auth/callback".equals(uri.getPath())||uri.getFragment()!=null||!state.equals(uri.getQueryParameter("state")))return null;for(String key:new String[]{"state","code","client_id","error"})if(uri.getQueryParameters(key).size()>1)return null;return uri;}catch(RuntimeException e){return null;}}
    public static void cancelLogin(){LoginAttempt attempt=pending;if(attempt!=null){attempt.cancelled=true;loginMessage="로그인을 취소했습니다. 다시 로그인할 수 있습니다.";attempt.close();}}
    static boolean hasPlanScope(JSONObject token){return Arrays.asList(token.optString("scope").trim().split("\\s+")).contains("chatgpt.tokens.use.direct");}
    private static JSONObject validateId(String jwt,String client,String nonce) throws Exception {
        String[] parts=jwt.split("\\.");if(parts.length!=3)throw new VerificationFailure("ID 토큰 형식 오류");
        JSONObject head=new JSONObject(new String(decode(parts[0]),StandardCharsets.UTF_8));
        if(!"RS256".equals(head.optString("alg")))throw new VerificationFailure("지원하지 않는 ID 토큰 서명 방식");
        JSONObject discovery=json(AUTH+"/.well-known/openid-configuration","GET",null,null,null);
        String jwks=discovery.getString("jwks_uri");URL endpoint=new URL(jwks);
        if(!"https".equals(endpoint.getProtocol())||!"auth.openai.com".equals(endpoint.getHost())||endpoint.getUserInfo()!=null||endpoint.getPort()!=-1)throw new VerificationFailure("인증키 서버 검증 실패");
        JSONArray keys=json(jwks,"GET",null,null,null).getJSONArray("keys");PublicKey publicKey=null;
        for(int i=0;i<keys.length();i++){JSONObject k=keys.getJSONObject(i);if(head.getString("kid").equals(k.optString("kid"))&&"RSA".equals(k.optString("kty")))
            publicKey=KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(new BigInteger(1,decode(k.getString("n"))),new BigInteger(1,decode(k.getString("e")))));}
        if(publicKey==null)throw new VerificationFailure("ID 토큰 서명 키 없음");Signature signature=Signature.getInstance("SHA256withRSA");signature.initVerify(publicKey);
        signature.update((parts[0]+"."+parts[1]).getBytes(StandardCharsets.US_ASCII));if(!signature.verify(decode(parts[2])))throw new VerificationFailure("ID 토큰 서명 검증 실패");
        JSONObject claim=new JSONObject(new String(decode(parts[1]),StandardCharsets.UTF_8));Object aud=claim.opt("aud");
        boolean audience=client.equals(aud);if(aud instanceof JSONArray)for(int i=0;i<((JSONArray)aud).length();i++)audience|=client.equals(((JSONArray)aud).optString(i));
        if(!AUTH.equals(claim.optString("iss"))||!audience||claim.optLong("exp")<=System.currentTimeMillis()/1000
                ||(nonce!=null&&!nonce.equals(claim.optString("nonce")))||claim.optString("sub").isEmpty())throw new VerificationFailure("ID 토큰 계정 검증 실패");
        return claim;
    }
    public static synchronized String accessToken(Context c) throws Exception {
        return authorization(c).token();
    }
    public static synchronized Authorization authorization(Context c)throws Exception{JSONObject all=SecretStore.load(c);String active=all.optString("active");return new Authorization(accessToken(c,active),active);}
    public static synchronized String accessToken(Context c,String active) throws Exception {
        JSONObject all=SecretStore.load(c);
        if("api".equals(active))throw new VerificationFailure("ChatGPT 계정으로 로그인하세요.");
        JSONObject a=all.optJSONObject("accounts")==null?null:all.getJSONObject("accounts").optJSONObject(active);
        if(a==null)throw new VerificationFailure("GPT 연결 화면에서 로그인하세요.");
        if(!hasPlanScope(a))throw new VerificationFailure("이 계정은 ChatGPT 요약 권한을 승인하지 않았습니다. 저장된 계정으로 다시 로그인해 사용 권한을 승인하세요.");
        if(a.optString("access_token").isEmpty()||a.optString("refresh_token").isEmpty()&&a.optLong("expires_at")<System.currentTimeMillis()+60000)throw new VerificationFailure("ChatGPT 인증이 만료됐습니다. 저장된 계정으로 다시 로그인하세요.");
        if(a.optLong("expires_at")<System.currentTimeMillis()+60000){
            Map<String,String> fields=new LinkedHashMap<>();fields.put("grant_type","refresh_token");fields.put("client_id",active);fields.put("refresh_token",a.getString("refresh_token"));fields.put("resource",API);
            JSONObject fresh;try{fresh=json(AUTH+"/api/accounts/oauth/token","POST",null,"application/x-www-form-urlencoded",form(fields));}catch(AuthFailure e){if(e.expired()){a.remove("access_token");a.remove("refresh_token");a.remove("expires_at");SecretStore.save(c,all);throw new VerificationFailure("ChatGPT 인증이 만료되거나 연결이 해제됐습니다. 저장된 계정으로 다시 로그인하세요.");}throw e;}
            if(fresh.optString("access_token").isEmpty())throw new VerificationFailure("인증 갱신 응답에 액세스 토큰이 없습니다.");
            if(fresh.has("id_token")){JSONObject identity=validateId(fresh.getString("id_token"),active,null);if(!a.getString("sub").equals(identity.getString("sub")))throw new VerificationFailure("갱신 계정 불일치");}
            for(Iterator<String> i=fresh.keys();i.hasNext();){String k=i.next();a.put(k,fresh.get(k));}
            a.put("expires_at",System.currentTimeMillis()+fresh.optLong("expires_in",3600)*1000);SecretStore.save(c,all);
            if(!hasPlanScope(a))throw new VerificationFailure("ChatGPT 사용 권한이 없습니다. 저장된 계정으로 다시 로그인하세요.");
        }return a.getString("access_token");
    }
    public static List<Model> models(Context c) throws Exception {
        JSONObject r=json(API+"/models","GET",accessToken(c),null,null);List<Model> result=new ArrayList<>();
        JSONArray a=r.optJSONArray("models");boolean oauth=a!=null;if(a==null)a=r.optJSONArray("data");
        if(a!=null)for(int i=0;i<a.length();i++){
            JSONObject m=a.getJSONObject(i);String id=m.optString(oauth?"slug":"id");
            if(oauth&&!"list".equals(m.optString("visibility")))continue;
            if(!oauth&&(!id.startsWith("gpt-")||id.startsWith("gpt-3.")||id.contains("audio")||id.contains("realtime")||id.contains("transcribe")||id.contains("image")||id.contains("search")||id.contains("tts")))continue;
            result.add(new Model(id,m.optString("display_name",id),m.optLong("context_window",0),m.optLong("max_output_tokens",0)));
        }if(result.isEmpty())throw new VerificationFailure("선택 가능한 텍스트 모델이 없습니다.");return result;
    }
    public static void select(Context c,String id) throws Exception {
        synchronized(ChatGptAuth.class){JSONObject all=SecretStore.load(c);JSONObject accounts=all.optJSONObject("accounts");if(accounts==null||!accounts.has(id))throw new VerificationFailure("저장된 계정이 없습니다.");all.put("active",id);SecretStore.save(c,all);}
        c.getSharedPreferences("chatgpt_connection",0).edit().remove("model").putString("revision",UUID.randomUUID().toString()).apply();
    }
    public static synchronized List<Model> accounts(Context c)throws Exception {
        List<Model> result=new ArrayList<>();JSONObject all=SecretStore.load(c),accounts=all.optJSONObject("accounts");
        if(accounts!=null)for(Iterator<String> i=accounts.keys();i.hasNext();){String id=i.next();result.add(new Model(id,accounts.getJSONObject(id).optString("email","ChatGPT 계정")));}return result;
    }
    public static synchronized boolean connected(Context c)throws Exception {
        JSONObject all=SecretStore.load(c),accounts=all.optJSONObject("accounts");JSONObject a=accounts==null?null:accounts.optJSONObject(all.optString("active"));
        return a!=null&&hasPlanScope(a)&&!a.optString("access_token").isEmpty()&&(a.optLong("expires_at")>System.currentTimeMillis()+60000||!a.optString("refresh_token").isEmpty());
    }
    public static synchronized String signOut(Context c) throws Exception {
        cancelLogin();
        loginMessage="";
        JSONObject all=SecretStore.load(c);String active=all.optString("active");String message="연결을 해제했습니다.";
        if(!active.isEmpty()&&!"api".equals(active)){
            JSONObject a=all.getJSONObject("accounts").getJSONObject(active);
            if(a.has("refresh_token"))try{
                String endpoint=json(AUTH+"/.well-known/openid-configuration","GET",null,null,null).getString("revocation_endpoint");
                if(!endpoint.startsWith(AUTH+"/"))throw new VerificationFailure("인증 해제 서버 오류");
                Map<String,String> f=new LinkedHashMap<>();f.put("token",a.getString("refresh_token"));f.put("token_type_hint","refresh_token");f.put("client_id",active);
                json(endpoint,"POST",null,"application/x-www-form-urlencoded",form(f));
            }catch(Exception e){message="기기에서 로그아웃했습니다. 서버 연결 해제는 확인하지 못했습니다. ChatGPT 설정에서 앱 연결을 해제할 수 있습니다.";}
            a.remove("access_token");a.remove("refresh_token");a.remove("id_token");a.remove("expires_at");
        }else all.remove("api_key");
        all.remove("active");synchronized(ChatGptAuth.class){SecretStore.save(c,all);}c.getSharedPreferences("chatgpt_connection",0).edit().remove("model").putString("revision",UUID.randomUUID().toString()).apply();return message;
    }
}
