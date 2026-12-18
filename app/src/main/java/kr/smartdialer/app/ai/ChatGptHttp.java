package kr.smartdialer.app.ai;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import kr.smartdialer.app.BuildConfig;

/** Official HTTPS only. Test transport cannot be enabled in release builds. */
public final class ChatGptHttp {
    public interface Transport { HttpURLConnection open(URL url) throws Exception; }
    private static volatile Transport fixture;
    public static void testTransport(Transport value) {
        if(!BuildConfig.DEBUG)throw new SecurityException("Debug transport only");
        fixture=value;
    }
    public static HttpURLConnection openOfficial(URL url)throws Exception {
        if(!"https".equals(url.getProtocol())||url.getUserInfo()!=null||url.getPort()!=-1||
                !("api.openai.com".equals(url.getHost())||"auth.openai.com".equals(url.getHost())))
            throw new IOException("공식 OpenAI HTTPS 서버만 허용됩니다.");
        HttpURLConnection c=BuildConfig.DEBUG&&fixture!=null?fixture.open(url):(HttpURLConnection)url.openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(20000);c.setReadTimeout(120000);return c;
    }
    public static byte[] readBytes(InputStream in,int max)throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int count;
        while((count=in.read(buffer))!=-1){if(out.size()+count>max)throw new IOException("응답 크기 제한 초과");out.write(buffer,0,count);}return out.toByteArray();
    }
    public static String read(InputStream in,int max)throws IOException {return new String(readBytes(in,max),StandardCharsets.UTF_8);}
    public static String safeError(Exception e) {
        if(e instanceof ChatGptAuth.VerificationFailure)return e.getMessage();
        if(e instanceof ChatGptAuth.AuthFailure)return e.getMessage();
        if(e instanceof UnknownHostException)return "서버 주소를 찾지 못했습니다. 네트워크를 확인하세요.";
        if(e instanceof SocketTimeoutException)return "연결 시간이 초과됐습니다. 다시 시도하세요.";
        return "연결 또는 인증 검증에 실패했습니다. 네트워크와 계정 권한을 확인하고 다시 시도하세요.";
    }
    private ChatGptHttp(){}
}
