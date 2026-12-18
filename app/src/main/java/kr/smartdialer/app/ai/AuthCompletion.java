package kr.smartdialer.app.ai;

/** Browser-only completion UI. No OAuth codes, tokens or identity are included. */
final class AuthCompletion {
    static final String RETURN_URI="smartdialer://auth/return";
    static final String RETURN_INTENT="intent://auth/return#Intent;scheme=smartdialer;package=kr.smartdialer.app;end";
    static String page(boolean success,boolean permission){
        String title=success?"완료되었습니다.":"로그인을 완료하지 못했습니다.";
        String detail=success?(permission?"ChatGPT 연결이 완료되었습니다.":"로그인은 완료됐지만 ChatGPT 사용 권한 승인이 필요합니다."):"Smart Dialer에서 연결 상태를 확인하고 다시 시도해 주세요.";
        return "<!doctype html><html lang='ko'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Smart Dialer</title>"
                +"<style>html{font-family:system-ui,sans-serif;background:#f5f3ee;color:#242b25}body{margin:0;min-height:100dvh;display:grid;place-items:center;padding:24px;box-sizing:border-box}dialog{position:relative;margin:auto;border:0;border-radius:24px;padding:32px 24px;width:min(360px,100%);box-sizing:border-box;box-shadow:0 12px 48px #20302024;background:white;text-align:center}h1{font-size:23px;margin:0 0 16px}p{font-size:15px;line-height:1.6;margin:0 0 24px;color:#576057}a{display:block;border-radius:12px;padding:15px;background:#365d48;color:white;text-decoration:none;font-weight:600}</style>"
                +"<body><dialog open aria-modal='true' aria-labelledby='title'><h1 id='title'>"+title+"</h1><p>"+detail+"</p><a id='confirm' role='button' href='"+RETURN_INTENT+"'>확인</a></dialog></body></html>";
    }
    private AuthCompletion(){}
}
