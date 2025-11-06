package com.example.controller;

import com.example.dto.ApiResponse;
import com.example.entity.User;
import com.example.service.WechatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import javax.servlet.http.HttpSession;

@Controller
@RequiredArgsConstructor
@Slf4j
public class HomeController {
    
    private final WechatService wechatService;
    
    /**
     * 首页 - 智能检查用户状态并跳转
     */
    @GetMapping("/")
    public String home(HttpSession session) {
        User user = (User) session.getAttribute("user");
        
        // 如果session中有用户信息，需要检查用户是否仍然关注公众号
        if (user != null) {
            try {
                String openId = user.getOpenId();
                log.info("检查用户关注状态: {}", openId);
                
                // 实时检查用户是否仍然关注公众号
                boolean isSubscribed = wechatService.isUserSubscribed(openId);
                
                if (isSubscribed) {
                    log.info("用户已登录且仍关注公众号，跳转到用户信息页面: {}", user.getNickname());
                    return "redirect:/user/profile";
                } else {
                    log.warn("用户已取消关注公众号，清除会话并重新登录: {}", openId);
                    // 清除会话信息
                    session.invalidate();
                    // 跳转到登录页面
                    return "redirect:/qr/login";
                }
            } catch (Exception e) {
                log.error("检查用户关注状态失败: {}", user.getOpenId(), e);
                // 检查失败时，为了安全起见，清除会话并重新登录
                session.invalidate();
                return "redirect:/qr/login";
            }
        }
        
        // 未登录用户，直接跳转到二维码登录页面
        log.info("用户未登录，跳转到二维码登录页面");
        return "redirect:/qr/login";
    }
    
    /**
     * 健康检查
     */
    @GetMapping("/health")
    @ResponseBody
    public ApiResponse<String> health() {
        return ApiResponse.success("应用程序运行正常");
    }
    
    /**
     * API信息
     */
    @GetMapping("/api/info")
    @ResponseBody
    public ApiResponse<Object> apiInfo() {
        return ApiResponse.success("API信息", new Object() {
            public final String name = "微信Keycloak认证系统";
            public final String version = "1.0.0";
            public final String[] endpoints = {
                "GET /wechat/login - 微信登录",
                "GET /user/profile - 用户资料页面",
                "GET /user/api/profile - 用户资料API",
                "GET /user/api/status - 用户状态API",
                "GET /keycloak/health - Keycloak健康检查"
            };
        });
    }
}