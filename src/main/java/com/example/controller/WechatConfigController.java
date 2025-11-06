package com.example.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/wechat/config")
@Slf4j
public class WechatConfigController {
    
    @Value("${wechat.app-id}")
    private String appId;
    
    @Value("${wechat.redirect-uri}")
    private String redirectUri;
    
    @Value("${wechat.token}")
    private String token;
    
    /**
     * 检查微信配置信息
     */
    @GetMapping("/check")
    public Map<String, Object> checkConfig() {
        Map<String, Object> result = new HashMap<>();
        
        result.put("appId", appId);
        result.put("redirectUri", redirectUri);
        result.put("tokenConfigured", token != null && !token.isEmpty());
        
        // 检查redirect_uri格式
        boolean isValidUri = redirectUri.startsWith("http://") || redirectUri.startsWith("https://");
        result.put("redirectUriValid", isValidUri);
        
        // 提取域名用于微信后台配置
        String domain = extractDomain(redirectUri);
        result.put("domainForWechatConfig", domain);
        
        // 生成完整的授权URL用于测试
        String authUrl = String.format(
            "https://open.weixin.qq.com/connect/oauth2/authorize?appid=%s&redirect_uri=%s&response_type=code&scope=snsapi_userinfo&state=test#wechat_redirect",
            appId, redirectUri
        );
        result.put("testAuthUrl", authUrl);
        
        return result;
    }
    
    private String extractDomain(String url) {
        try {
            if (url.startsWith("http://")) {
                url = url.substring(7);
            } else if (url.startsWith("https://")) {
                url = url.substring(8);
            }
            
            int slashIndex = url.indexOf('/');
            if (slashIndex > 0) {
                url = url.substring(0, slashIndex);
            }
            
            // 移除端口号（微信后台配置不需要端口号）
            int colonIndex = url.indexOf(':');
            if (colonIndex > 0) {
                url = url.substring(0, colonIndex);
            }
            
            return url;
        } catch (Exception e) {
            return url;
        }
    }
}