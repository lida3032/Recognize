package com.wozai.shibie.common;

import java.util.Base64;

/** 图片入参统一解码：接受纯 base64，也接受 data URL。 */
public final class Images {

    private Images() {
    }

    public static byte[] decodeBase64(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "image 不能为空");
        }
        String data = raw.trim();
        if (data.startsWith("data:")) {
            int comma = data.indexOf(',');
            if (comma > 0) {
                data = data.substring(comma + 1);
            }
        }
        try {
            return Base64.getMimeDecoder().decode(data);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "image 不是合法的 base64");
        }
    }
}
