package kr.smartdialer.localai

data class LocalModelSpec(val id: String, val label: String, val bytes: Long, val sha256: String, val url: String, val license: String) {
    companion object {
        val CLOVA = LocalModelSpec("clova", "HyperCLOVA X SEED Text Instruct 1.5B",1133974368L,
            "95659a99a087fe5803150f47569dd55716a6806b6c3bf18e901ca0d341a701e4",
            "https://huggingface.co/kexplo/HyperCLOVAX-SEED-Text-Instruct-1.5B-Q4_K_M-GGUF/resolve/af088d9c68f080dde8da0b09b2e29db8e6684076/hyperclovax-seed-text-instruct-1.5b-q4_k_m.gguf",
            "HyperCLOVA X SEED License · 원본 모델 이용 조건 확인 필요 · 커뮤니티 GGUF 변환본")
        val EXAONE = LocalModelSpec("exaone", "EXAONE 4.0 1.2B",812437792L,
            "7b5e753540183ae4d56e6febd9b48cdd944de53386e6faa8f51c8f98cb2b47df",
            "https://huggingface.co/LGAI-EXAONE/EXAONE-4.0-1.2B-GGUF/resolve/162446400ea4596377a3ce1d3ddffa32971af0a6/EXAONE-4.0-1.2B-Q4_K_M.gguf",
            "EXAONE AI Model License 1.2 NC · 비상업용 · 상업적 사용은 별도 라이선스 필요")
    }
}
