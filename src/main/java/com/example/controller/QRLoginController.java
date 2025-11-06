package com.example.controller;

import com.example.dto.ApiResponse;
import com.example.service.WechatService;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.servlet.http.HttpSession;

@Controller
@RequestMapping("/qr")
@RequiredArgsConstructor
@Slf4j
public class QRLoginController {
    
    private final WechatService wechatService;
    
    @Value("${wechat.redirect-uri}")
    private String redirectUri;
    
    @Value("${wechat.app-id}")
    private String appId;
    
    // 存储二维码状态的内存缓存
    private static final ConcurrentHashMap<String, QRCodeStatus> qrCodeCache = new ConcurrentHashMap<>();
    
    // ThreadLocal存储当前线程的loginId
    private static final ThreadLocal<String> currentLoginId = new ThreadLocal<>();
    
    // 跨线程的loginId缓存（用于解决ThreadLocal线程隔离问题）
    private static final ConcurrentHashMap<String, LoginIdInfo> loginIdCache = new ConcurrentHashMap<>();
    
    /**
     * 扫码登录页面（智能登录：已关注用户直接登录，未关注用户跳转关注）
     */
    @GetMapping("/login")
    public String qrLoginPage(Model model) {
        // 生成唯一的登录ID
        String loginId = UUID.randomUUID().toString();
        
        try {
            // 将loginId存储到ThreadLocal和跨线程缓存中
            setCurrentLoginId(loginId);
            
            // 使用带参数的二维码，支持已关注用户直接登录
            String qrCodeUrl = wechatService.generateLoginQRCode(loginId);
            
            // 初始化登录状态
            qrCodeCache.put(loginId, new QRCodeStatus("waiting", null, System.currentTimeMillis()));
            
            model.addAttribute("qrId", loginId);
            model.addAttribute("qrCodeUrl", qrCodeUrl);
            model.addAttribute("appId", appId);
            model.addAttribute("redirectUri", redirectUri);
            
            log.info("生成智能登录页面，登录ID: {}, 二维码URL: {}", loginId, qrCodeUrl);
            
            return "qr-login-smart";
        } catch (Exception e) {
            log.error("生成智能登录页面失败", e);
            model.addAttribute("error", "生成登录页面失败: " + e.getMessage());
            return "error";
        } finally {
            // 清理ThreadLocal，避免内存泄漏
            // 注意：这里不应该立即清理，因为后续的请求可能需要使用这个loginId
            // 清理操作应该在登录完成或超时后进行
            log.debug("qrLoginPage方法执行完成，ThreadLocal中的loginId: {}", currentLoginId.get());
        }
    }
    
    /**
     * 传统扫码登录页面（兼容旧方式）
     */
    @GetMapping("/login-legacy")
    public String qrLoginLegacyPage(Model model) {
        // 生成唯一的二维码ID
        String qrId = UUID.randomUUID().toString();
        
        // 创建微信公众号直接关注URL，包含二维码ID作为state参数
        // 用户扫码后会直接看到微信原生的公众号页面
        try {
            String encodedRedirectUri = URLEncoder.encode(redirectUri, "UTF-8");
            String authUrl = wechatService.getDirectSubscribeUrl(encodedRedirectUri, qrId);
            
            // 初始化二维码状态
            qrCodeCache.put(qrId, new QRCodeStatus("waiting", null, System.currentTimeMillis()));
            
            model.addAttribute("qrId", qrId);
            model.addAttribute("authUrl", authUrl);
            
            log.info("生成传统扫码登录页面，二维码ID: {}", qrId);
            
            return "qr-login";
        } catch (Exception e) {
            log.error("生成传统扫码登录页面失败", e);
            model.addAttribute("error", "生成登录页面失败");
            return "error";
        }
    }
    
    /**
     * 检查二维码扫描状态
     */
    @GetMapping("/status/{qrId}")
    @ResponseBody
    public ApiResponse<QRCodeStatus> checkQRStatus(HttpSession session,@PathVariable String qrId) {
        QRCodeStatus status = qrCodeCache.get(qrId);
        
        if (status == null) {
            return ApiResponse.error("二维码已过期");
        }
        
        // 检查是否超时（5分钟）
        if (System.currentTimeMillis() - status.getTimestamp() > 300000) {
            qrCodeCache.remove(qrId);
            return ApiResponse.error("二维码已过期");
        }
        
        // 如果状态还是waiting，尝试主动检查是否有已关注用户扫码
        if ("waiting".equals(status.getStatus())) {
            tryDetectSubscribedUserLogin(qrId);
            // 重新获取状态，可能已经被更新
            status = qrCodeCache.get(qrId);
        }
        
        return ApiResponse.success("状态查询成功", status);
    }
    
    /**
     * 尝试检测已关注用户的登录（用于处理已关注用户扫码但不触发callback的情况）
     */
    private void tryDetectSubscribedUserLogin(String qrId) {
        try {
            // 这里可以实现一些启发式检测逻辑
            // 比如检查最近是否有用户访问了相关页面等
            // 由于微信的限制，我们主要依赖轮询和用户主动操作
            
            log.debug("尝试检测已关注用户登录: qrId={}", qrId);
            
            // 可以在这里添加更多的检测逻辑
            // 例如：检查是否有用户最近访问了公众号等
            
        } catch (Exception e) {
            log.error("检测已关注用户登录失败: qrId={}", qrId, e);
        }
    }

    
    /**
     * 静态方法：更新二维码状态（供其他控制器调用）
     */
    public static void updateQRCodeStatus(String qrId, String status, Object data) {
        if (qrCodeCache.containsKey(qrId)) {
            qrCodeCache.put(qrId, new QRCodeStatus(status, data, System.currentTimeMillis()));
        }
    }
    
    /**
     * 关注等待页面
     */
    @GetMapping("/subscribe-waiting")
    public String subscribeWaiting(@RequestParam("qrId") String qrId, Model model) {
        model.addAttribute("qrId", qrId);
        log.info("显示关注等待页面，二维码ID: {}", qrId);
        return "subscribe-waiting";
    }
    
    /**
     * 登录成功页面（临时页面，用于显示成功消息）
     */
    @GetMapping("/login-success")
    public String loginSuccess(@RequestParam(value = "message", required = false) String message, Model model) {
        model.addAttribute("message", message != null ? message : "登录成功");
        log.info("显示登录成功页面");
        
        // 这个页面会立即跳转到用户信息页面
        return "login-success";
    }


    /**
     * 获取当前线程的loginId（优先ThreadLocal，备用跨线程缓存）
     */
    public static String getCurrentLoginId() {
        // 优先从ThreadLocal获取
        String loginId = currentLoginId.get();
        if (loginId != null) {
            log.debug("从ThreadLocal获取loginId: {}", loginId);
            return loginId;
        }
        
        // ThreadLocal为空时，尝试从跨线程缓存获取最近的loginId
        String recentLoginId = getMostRecentLoginId();
        if (recentLoginId != null) {
            log.debug("从跨线程缓存获取最近的loginId: {}", recentLoginId);
            return recentLoginId;
        }
        
        log.debug("ThreadLocal和跨线程缓存中都没有找到loginId");
        return null;
    }
    
    /**
     * 设置当前线程的loginId（同时存储到ThreadLocal和跨线程缓存）
     */
    public static void setCurrentLoginId(String loginId) {
        // 存储到ThreadLocal
        currentLoginId.set(loginId);
        LoginIdInfo loginIdInfo=  new LoginIdInfo();
        loginIdInfo.setLoginId(loginId);
        loginIdInfo.setTimestamp(System.currentTimeMillis());
        // 同时存储到跨线程缓存
        loginIdCache.put(loginId, loginIdInfo);
        
        log.debug("设置loginId到ThreadLocal和跨线程缓存: {}", loginId);
    }
    

    

    
    /**
     * 获取最近的loginId（从跨线程缓存）
     */
    private static String getMostRecentLoginId() {
        long currentTime = System.currentTimeMillis();
        long timeWindow = 300000; // 5分钟时间窗口
        
        String mostRecentLoginId = null;
        long mostRecentTime = 0;
        
        // 清理过期的loginId
        loginIdCache.entrySet().removeIf(entry -> 
            currentTime - entry.getValue().getTimestamp() > timeWindow
        );
        
        // 查找最近的loginId
        for (LoginIdInfo info : loginIdCache.values()) {
            if (info.getTimestamp() > mostRecentTime) {
                mostRecentTime = info.getTimestamp();
                mostRecentLoginId = info.getLoginId();
            }
        }
        
        return mostRecentLoginId;
    }
    

    
    /**
     * 查找最近的等待中登录会话（供WechatService调用）
     */
    public static String findRecentPendingLoginSession() {
        try {
            long currentTime = System.currentTimeMillis();
            long timeWindow = 300000; // 5分钟时间窗口
            
            // 遍历所有等待中的登录会话，找到最近创建的
            String mostRecentQrId = null;
            long mostRecentTime = 0;
            
            for (java.util.Map.Entry<String, QRCodeStatus> entry : qrCodeCache.entrySet()) {
                String qrId = entry.getKey();
                QRCodeStatus status = entry.getValue();
                
                // 检查是否是等待中的会话且在时间窗口内
                if ("waiting".equals(status.getStatus()) && 
                    (currentTime - status.getTimestamp()) < timeWindow) {
                    
                    if (status.getTimestamp() > mostRecentTime) {
                        mostRecentTime = status.getTimestamp();
                        mostRecentQrId = qrId;
                    }
                }
            }
            
            if (mostRecentQrId != null) {
                log.info("找到最近的等待中登录会话: qrId={}, 创建时间差: {}ms", 
                    mostRecentQrId, currentTime - mostRecentTime);
            }
            
            return mostRecentQrId;
            
        } catch (Exception e) {
            log.error("查找最近等待中登录会话失败", e);
            return null;
        }
    }
    
    /**
     * LoginId信息类（用于跨线程存储）
     */
    @Data
    public static class LoginIdInfo {

        private String loginId;
        private long timestamp;
        private String sessionId; // 可选：用于更精确的匹配
    }
    
    /**
     * 二维码状态类
     */
    public static class QRCodeStatus {
        private String status; // waiting, scanned, confirmed, expired
        private Object data;
        private long timestamp;
        
        public QRCodeStatus(String status, Object data, long timestamp) {
            this.status = status;
            this.data = data;
            this.timestamp = timestamp;
        }
        
        // Getters and Setters
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Object getData() { return data; }
        public void setData(Object data) { this.data = data; }
        public long getTimestamp() { return timestamp; }
        public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
    }
}