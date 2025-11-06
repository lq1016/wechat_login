package com.example.util;

import lombok.extern.slf4j.Slf4j;
import org.apache.http.client.CookieStore;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.cookie.Cookie;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * HttpClient 工具类 - 支持 Cookie 自动管理
 * 
 * 这个工具类可以在任何环境下使用，不依赖 Spring 容器
 */
@Slf4j
public class HttpClientUtil {
    
    private final CloseableHttpClient httpClient;
    private final CookieStore cookieStore;
    
    /**
     * 构造函数 - 自动初始化 HttpClient 和 CookieStore
     */
    public HttpClientUtil() {
        // 创建 Cookie 存储
        this.cookieStore = new BasicCookieStore();
        
        // 创建带有 Cookie 管理的 HttpClient，禁用自动重定向
        this.httpClient = HttpClients.custom()
                .setDefaultCookieStore(cookieStore)
                .disableRedirectHandling() // 禁用自动重定向处理
                .build();
        
        log.info("HttpClientUtil 初始化完成，Cookie 自动管理已启用");
    }
    
    /**
     * 执行 GET 请求
     */
    public HttpResponse get(String url) {
        return get(url, null);
    }
    
    /**
     * 执行 GET 请求（带请求头）
     */
    public HttpResponse get(String url, Map<String, String> headers) {
        HttpGet httpGet = new HttpGet(url);
        
        // 设置请求头
        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                httpGet.setHeader(header.getKey(), header.getValue());
            }
        }
        
        return executeRequest(httpGet, "GET", url);
    }
    
    /**
     * 执行 POST 请求
     */
    public HttpResponse post(String url, String body) {
        return post(url, body, null);
    }
    
    /**
     * 执行 POST 请求（带请求头）
     */
    public HttpResponse post(String url, String body, Map<String, String> headers) {
        HttpPost httpPost = new HttpPost(url);
        
        // 设置请求头
        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                httpPost.setHeader(header.getKey(), header.getValue());
            }
        }
        
        // 设置请求体
        if (body != null) {
            try {
                httpPost.setEntity(new StringEntity(body, "UTF-8"));
            } catch (Exception e) {
                log.error("设置请求体失败", e);
                return new HttpResponse(500, "设置请求体失败: " + e.getMessage(), new HashMap<>());
            }
        }
        
        return executeRequest(httpPost, "POST", url);
    }
    
    /**
     * 执行 POST 请求（JSON 格式）
     */
    public HttpResponse postJson(String url, String jsonBody) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        return post(url, jsonBody, headers);
    }
    
    /**
     * 执行 POST 请求（表单格式）
     */
    public HttpResponse postForm(String url, String formBody) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        return post(url, formBody, headers);
    }
    
    /**
     * 执行 PUT 请求
     */
    public HttpResponse put(String url, String body) {
        return put(url, body, null);
    }
    
    /**
     * 执行 PUT 请求（带请求头）
     */
    public HttpResponse put(String url, String body, Map<String, String> headers) {
        HttpPut httpPut = new HttpPut(url);
        
        // 设置请求头
        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                httpPut.setHeader(header.getKey(), header.getValue());
            }
        }
        
        // 设置请求体
        if (body != null) {
            try {
                httpPut.setEntity(new StringEntity(body, "UTF-8"));
            } catch (Exception e) {
                log.error("设置请求体失败", e);
                return new HttpResponse(500, "设置请求体失败: " + e.getMessage(), new HashMap<>());
            }
        }
        
        return executeRequest(httpPut, "PUT", url);
    }
    
    /**
     * 执行 PUT 请求（JSON 格式）
     */
    public HttpResponse putJson(String url, String jsonBody) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        return put(url, jsonBody, headers);
    }
    
    /**
     * 执行请求的通用方法
     */
    private HttpResponse executeRequest(HttpUriRequest request, String method, String url) {
        try {
            log.debug("执行 {} 请求: {}", method, url);
            log.debug("当前 Cookie 数量: {}", cookieStore.getCookies().size());
            
            CloseableHttpResponse response = httpClient.execute(request);
            
            // 读取响应
            String responseBody = "";
            if (response.getEntity() != null) {
                responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
            }
            
            int statusCode = response.getStatusLine().getStatusCode();
            
            // 获取响应头
            Map<String, String> responseHeaders = new HashMap<>();
            if (response.getAllHeaders() != null) {
                for (org.apache.http.Header header : response.getAllHeaders()) {
                    responseHeaders.put(header.getName(), header.getValue());
                }
            }
            
            // 记录 Cookie 变化
            List<Cookie> cookies = cookieStore.getCookies();
            log.debug("{} 请求完成，状态码: {}, 响应长度: {}, Cookie 数量: {}", 
                method, statusCode, responseBody.length(), cookies.size());
            
            if (!cookies.isEmpty()) {
                log.debug("当前 Cookies:");
                for (Cookie cookie : cookies) {
                    log.debug("  {} = {} (Domain: {}, Path: {})", 
                        cookie.getName(), 
                        cookie.getValue().length() > 50 ? cookie.getValue().substring(0, 50) + "..." : cookie.getValue(),
                        cookie.getDomain(), 
                        cookie.getPath());
                }
            }
            
            response.close();
            
            return new HttpResponse(statusCode, responseBody, responseHeaders);
            
        } catch (Exception e) {
            log.error("执行 {} 请求失败: {}", method, url, e);
            return new HttpResponse(500, "请求执行失败: " + e.getMessage(), new HashMap<>());
        }
    }
    
    /**
     * 获取所有 Cookie
     */
    public List<Cookie> getCookies() {
        return cookieStore.getCookies();
    }
    
    /**
     * 根据名称获取 Cookie
     */
    public Cookie getCookie(String name) {
        List<Cookie> cookies = cookieStore.getCookies();
        for (Cookie cookie : cookies) {
            if (cookie.getName().equals(name)) {
                return cookie;
            }
        }
        return null;
    }
    
    /**
     * 获取 Cookie 值
     */
    public String getCookieValue(String name) {
        Cookie cookie = getCookie(name);
        return cookie != null ? cookie.getValue() : null;
    }
    
    /**
     * 清除所有 Cookie
     */
    public void clearCookies() {
        cookieStore.clear();
        log.info("已清除所有 Cookie");
    }
    
    /**
     * 获取 Cookie 信息摘要
     */
    public Map<String, Object> getCookieInfo() {
        List<Cookie> cookies = cookieStore.getCookies();
        Map<String, Object> info = new HashMap<>();
        
        info.put("count", cookies.size());
        
        Map<String, String> cookieMap = new HashMap<>();
        for (Cookie cookie : cookies) {
            String value = cookie.getValue();
            // 对于长 Cookie 值，只显示前50个字符
            if (value.length() > 50) {
                value = value.substring(0, 50) + "...";
            }
            cookieMap.put(cookie.getName(), value);
        }
        info.put("cookies", cookieMap);
        
        return info;
    }
    
    /**
     * 检查响应是否为重定向
     */
    public boolean isRedirect(HttpResponse response) {
        int statusCode = response.getStatusCode();
        return statusCode == 301 || statusCode == 302 || statusCode == 303 || 
               statusCode == 307 || statusCode == 308;
    }
    
    /**
     * 获取重定向位置
     */
    public String getRedirectLocation(HttpResponse response) {
        return response.getHeader("Location");
    }
    
    /**
     * 手动处理重定向（如果需要的话）
     */
    public HttpResponse followRedirect(HttpResponse response) {
        return followRedirect(response, null);
    }
    
    /**
     * 手动处理重定向（带请求头）
     */
    public HttpResponse followRedirect(HttpResponse response, Map<String, String> headers) {
        if (!isRedirect(response)) {
            return response; // 不是重定向，直接返回原响应
        }
        
        String location = getRedirectLocation(response);
        if (location == null) {
            log.warn("重定向响应没有 Location 头");
            return response;
        }
        
        log.info("手动处理重定向到: {}", location);
        return get(location, headers);
    }
    
    /**
     * 关闭 HttpClient
     */
    public void close() {
        if (httpClient != null) {
            try {
                httpClient.close();
                log.info("HttpClient 已关闭");
            } catch (IOException e) {
                log.error("关闭 HttpClient 失败", e);
            }
        }
    }
    
    /**
     * HTTP 响应封装类
     */
    public static class HttpResponse {
        private final int statusCode;
        private final String body;
        private final Map<String, String> headers;
        
        public HttpResponse(int statusCode, String body, Map<String, String> headers) {
            this.statusCode = statusCode;
            this.body = body;
            this.headers = headers;
        }
        
        public int getStatusCode() {
            return statusCode;
        }
        
        public String getBody() {
            return body;
        }
        
        public Map<String, String> getHeaders() {
            return headers;
        }
        
        public String getHeader(String name) {
            return headers.get(name);
        }
        
        public boolean isSuccess() {
            return statusCode >= 200 && statusCode < 300;
        }
        
        @Override
        public String toString() {
            return String.format("HttpResponse{statusCode=%d, bodyLength=%d, headerCount=%d}", 
                statusCode, body != null ? body.length() : 0, headers.size());
        }
    }
}