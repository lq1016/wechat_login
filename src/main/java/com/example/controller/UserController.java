package com.example.controller;

import com.beust.jcommander.Strings;
import com.example.dto.ApiResponse;
import com.example.dto.UserStatusDto;
import com.example.entity.User;
import com.example.service.KeycloakImpersonationWithInfoService;
import com.example.service.UserService;
import com.example.service.WechatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpSession;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.web.servlet.RequestToViewNameTranslator;

@Controller
@RequestMapping("/user")
@RequiredArgsConstructor
@Slf4j
public class UserController {

    @Autowired
    WechatService wechatService;
    @Autowired
    KeycloakImpersonationWithInfoService keycloakImpersonationWithInfoService;


    /**
     * 用户信息页面 - 返回HTML视图
     */
    @GetMapping("/profile")
    public String userProfilePage(@RequestParam("wechatOpenId") String wechatOpenId,
                                  @RequestParam("keyCloakUserId") String keyCloakUserId,
                                  Model model) {
        if (Strings.isStringEmpty(wechatOpenId)) {
            log.info("用户未登录，重定向到微信登录页面");
            return "redirect:/qr/login";
        }
        
        try {
            // 检查用户是否仍然关注公众号
            boolean isSubscribed = wechatService.isUserSubscribed(wechatOpenId);
            
            if (!isSubscribed) {
                log.warn("用户已取消关注公众号，清除会话并重新登录: {}", wechatOpenId);
                return "redirect:/qr/login";
            }
            
            String userInfoJson = keycloakImpersonationWithInfoService.getUserInfo(keyCloakUserId);
            model.addAttribute("userInfo", userInfoJson);
            model.addAttribute("wechatOpenId", wechatOpenId);
            model.addAttribute("keyCloakUserId", keyCloakUserId);
            
            return "user-profile";
            
        } catch (Exception e) {
            log.error("获取用户信息失败: {}", wechatOpenId, e);
            model.addAttribute("error", "获取用户信息失败");
            return "error";
        }
    }

}