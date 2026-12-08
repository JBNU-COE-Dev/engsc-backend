package com.feel.backend.util;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * 로그인 시도 제한에 쓰는 접속 IP.
 * X-Real-IP는 위조할 수 있으므로, 설정이 켜져 있고 내부망(nginx)에서 온 요청일 때만 신뢰한다.
 */
@Component
public class ClientIpResolver {

    private static final int MAX_IP_LENGTH = 45;

    @Value("${app.auth.trust-proxy-headers:false}")
    private boolean trustProxyHeaders;

    public String resolve(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (trustProxyHeaders && isInternal(remoteAddr)) {
            String realIp = request.getHeader("X-Real-IP");
            if (StringUtils.hasText(realIp) && realIp.trim().length() <= MAX_IP_LENGTH) {
                return realIp.trim();
            }
        }
        return remoteAddr;
    }

    private static boolean isInternal(String ip) {
        try {
            InetAddress address = InetAddress.getByName(ip); // IP 문자열이므로 DNS 조회 없음
            return address.isLoopbackAddress() || address.isSiteLocalAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
