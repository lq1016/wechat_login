package com.example.service;

import com.example.dto.WechatUserInfo;
import com.example.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserService {
    
    private final KeycloakService keycloakService;

    /**
     * 自动注册用户
     */
    public String autoRegisterUser(String wechatOpenId) {
        log.info("开始自动注册用户: {}", wechatOpenId);
        return keycloakService.createKeycloakUser(wechatOpenId);
    }
}