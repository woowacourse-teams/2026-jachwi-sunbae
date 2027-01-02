package com.jachwisunbae.common.web;

import jakarta.servlet.http.HttpServletRequest;

public final class ClientAddress {

    private ClientAddress() {
    }

    public static String from(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Real-IP");
        // 로컬 Nginx가 덮어쓴 단일 주소만 쓴다.
        if (("127.0.0.1".equals(peer) || "::1".equals(peer) || "0:0:0:0:0:0:0:1".equals(peer))
                && forwarded != null && forwarded.matches("[0-9a-fA-F:.]{3,45}")) {
            return forwarded;
        }
        return peer;
    }
}
