package com.example.controller;

import com.example.dto.*;
import com.example.entity.User;
import com.example.service.UserService;
import com.example.service.WechatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpSession;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Optional;

@Controller
@RequestMapping("/wechat")
@RequiredArgsConstructor
@Slf4j
public class WechatAuthController {
    
    private final WechatService wechatService;
    private final UserService userService;
    
    @Value("${wechat.app-id}")
    private String appId;
    
    @Value("${wechat.redirect-uri}")
    private String redirectUri;
    
    @Value("${wechat.token}")
    private String wechatToken;
    
    @Value("${wechat.biz-id:}")
    private String bizId;

    /**
     * 微信公众号消息接收接口
     * 用户发送消息到公众号时，微信服务器会POST到这个接口
     */
    @PostMapping("/verify")
    @ResponseBody
    public String receiveMessage(@RequestParam("signature") String signature,
                               @RequestParam("timestamp") String timestamp,
                               @RequestParam("nonce") String nonce,
                               @RequestBody String xmlData) {
        try {
            log.info("收到微信消息 - signature: {}, timestamp: {}, nonce: {}", signature, timestamp, nonce);
            log.debug("消息内容: {}", xmlData);
            
            // 验证签名
            if (!checkSignature(signature, timestamp, nonce)) {
                log.warn("微信消息签名验证失败");
                return "签名验证失败";
            }
            
            // 这里可以处理用户发送的消息
            // 解析XML消息，根据消息类型进行相应处理
            String response = wechatService.processMessage(xmlData);
            
            return response;
        } catch (Exception e) {
            log.error("处理微信消息异常", e);
            return "success"; // 返回success避免微信重复推送
        }
    }
    
    /**
     * 验证微信签名
     */
    private boolean checkSignature(String signature, String timestamp, String nonce) {
        try {
            // 1. 将token、timestamp、nonce三个参数进行字典序排序
            String[] arr = new String[]{wechatToken, timestamp, nonce};
            Arrays.sort(arr);
            
            // 2. 将三个参数字符串拼接成一个字符串进行sha1加密
            StringBuilder content = new StringBuilder();
            for (String s : arr) {
                content.append(s);
            }
            
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(content.toString().getBytes());
            
            // 3. 将加密后的字符串与signature对比
            String tmpStr = bytesToHex(digest);
            
            return tmpStr.equals(signature);
        } catch (Exception e) {
            log.error("签名验证异常", e);
            return false;
        }
    }
    
    /**
     * 字节数组转十六进制字符串
     */
    private String bytesToHex(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte b : bytes) {
            result.append(String.format("%02x", b));
        }
        return result.toString();
    }

    
    /**
     * 微信授权回调处理
     */
    @GetMapping("/callback")
    public String wechatCallback(@RequestParam("code") String code,
                               @RequestParam(value = "state", required = false) String state,
                               HttpSession session,
                               Model model) {
        try {
            log.info("收到微信回调，code: {}, state: {}", code, state);
            
            // 1. 获取access_token
            WechatAccessToken accessToken = wechatService.getAccessToken(code);
            if (accessToken.getErrCode() != null && accessToken.getErrCode() != 0) {
                log.error("获取access_token失败: {}", accessToken.getErrMsg());
                model.addAttribute("error", "微信授权失败: " + accessToken.getErrMsg());
                return "error";
            }
            
            // 2. 检查用户关注状态（使用公众号API）
            boolean isSubscribed = wechatService.isUserSubscribed(accessToken.getOpenId());
            log.info("用户关注状态: {}", isSubscribed ? "已关注" : "未关注");
            
            // 获取用户基本信息
            WechatUserInfo userInfo = null;
            if (isSubscribed) {
                // 已关注用户，可以获取详细信息
                userInfo = wechatService.getUserInfoWithSubscriptionCheck(
                    accessToken.getAccessToken(), accessToken.getOpenId());
                log.info("获取到用户信息: {}", userInfo.getNickname());
            } else {
                // 未关注用户，创建基本信息
                userInfo = new WechatUserInfo();
                userInfo.setOpenId(accessToken.getOpenId());
                userInfo.setSubscribe(0);
            }
            
            // 3. 检查是否关注公众号
            if (!isSubscribed) {
                log.warn("用户未关注公众号: {}", userInfo.getOpenId());
                
                // 对于带参数二维码的情况，用户应该已经在公众号页面了
                // 这里不需要额外处理，因为用户扫码后直接到了公众号页面
                // 如果到了这里，说明用户可能是通过其他方式访问的
                
                return "redirect:/wechat/subscribe-guide?openId=" + userInfo.getOpenId() + 
                       "&redirectUrl=" + URLEncoder.encode("/user/profile", "UTF-8");
            }


            userService.autoRegisterUser(userInfo.getOpenId());
            // 5. 设置会话信息
            session.setAttribute("user", userInfo.getOpenId());
            session.setAttribute("openId",userInfo.getOpenId());
            
            // 6. 根据state参数决定后续处理
            if ("update_profile".equals(state)) {
                // 更新用户信息的情况
                log.info("用户通过网页授权更新个人信息: {}",userInfo.getOpenId());
                session.setAttribute("message", "个人信息更新成功！现在您可以看到完整的微信信息了。");
                return "redirect:/user/profile";
            } else if (state != null && state.length() > 10) { 
                // 二维码登录的情况 - 已关注用户直接登录
                try {
                    // 创建包含用户信息的数据对象
                    java.util.Map<String, Object> userData = new java.util.HashMap<>();
                    userData.put("openId", userInfo.getOpenId());
                    userData.put("user", userInfo.getOpenId());
                    userData.put("source", "subscribed_user_direct_login");
                    userData.put("timestamp", System.currentTimeMillis());
                    userData.put("redirectTo", "/user/profile");
                    
                    // 更新二维码状态为已确认，前端检测到后会跳转到用户信息页面
                    QRLoginController.updateQRCodeStatus(state, "confirmed", userData);
                    log.info("已关注用户登录成功，更新二维码状态: {} -> confirmed", state);
                    
                    // 返回一个简单的成功页面，让前端处理跳转
                    return "redirect:/qr/login-success?message=" + URLEncoder.encode("登录成功，正在跳转...", "UTF-8");
                } catch (Exception e) {
                    log.warn("更新二维码状态失败: {}", e.getMessage());
                }
            }
            
            // 默认跳转到用户信息页面
            return "redirect:/user/profile";
            
        } catch (Exception e) {
            log.error("微信回调处理失败", e);
            model.addAttribute("error", "登录处理失败: " + e.getMessage());
            return "error";
        }
    }
    
    /**
     * 关注引导页面
     */
    @GetMapping("/subscribe-guide")
    @ResponseBody
    public String subscribeGuide(@RequestParam("openId") String openId,
                               @RequestParam("redirectUrl") String redirectUrl) {
        try {
            return wechatService.createSubscribeGuidePage(openId, redirectUrl);
        } catch (Exception e) {
            log.error("生成关注引导页面失败", e);
            return "<html><body><h2>页面加载失败</h2><p>" + e.getMessage() + "</p></body></html>";
        }
    }
    
    /**
     * 检查用户关注状态API
     */
    @GetMapping("/check-subscription")
    @ResponseBody
    public ApiResponse<SubscriptionStatus> checkSubscription(@RequestParam("openId") String openId) {
        try {
            boolean isSubscribed = wechatService.isUserSubscribed(openId);
            String message = isSubscribed ? "已关注" : "未关注";
            SubscriptionStatus status = new SubscriptionStatus(isSubscribed, openId, message);
            return ApiResponse.success(message, status);
        } catch (Exception e) {
            log.error("检查关注状态失败", e);
            SubscriptionStatus status = new SubscriptionStatus(false, openId, "检查失败: " + e.getMessage());
            return ApiResponse.error("检查失败: " + e.getMessage());
        }
    }
    
    /**
     * 生成关注二维码API
     */
    @GetMapping("/qrcode")
    @ResponseBody
    public ApiResponse<QRCodeResponse> generateQRCode() {
        try {
            String qrCodeUrl = wechatService.generateSubscribeQRCode();
            QRCodeResponse qrCodeResponse = new QRCodeResponse(qrCodeUrl, null, 604800);
            return ApiResponse.success("二维码生成成功", qrCodeResponse);
        } catch (Exception e) {
            log.error("生成二维码失败", e);
            return ApiResponse.error("生成失败: " + e.getMessage());
        }
    }
}