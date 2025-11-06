package com.example.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/subscribe")
@Slf4j
public class SubscribeController {
    
    @Value("${wechat.qr-code-url:}")
    private String qrCodeUrl;
    
    @Value("${wechat.account-name:企搭}")
    private String accountName;
    
    /**
     * 显示公众号关注页面
     */
    @GetMapping("/guide")
    public String subscribeGuide(@RequestParam("qrId") String qrId, Model model) {
        model.addAttribute("qrId", qrId);
        model.addAttribute("qrCodeUrl", qrCodeUrl);
        model.addAttribute("accountName", accountName);
        
        log.info("显示公众号关注页面，二维码ID: {}", qrId);
        return "subscribe-guide";
    }
}