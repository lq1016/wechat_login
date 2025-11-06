package com.example.service;

import com.example.entity.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import lombok.val;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

// Keycloak Admin Client imports - 暂时注释掉，避免依赖冲突
// import org.keycloak.admin.client.Keycloak;
// import org.keycloak.admin.client.KeycloakBuilder;
// import org.keycloak.representations.AccessTokenResponse;
// import org.keycloak.OAuth2Constants;

import java.util.*;

@Service
@Slf4j
public class KeycloakService {
    
    @Value("${keycloak.auth-server-url}")
    private String keycloakServerUrl;

    @Value("${keycloak.realm}")
    private String realm;

    @Autowired
    private KeycloakImpersonationWithInfoService keycloakService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    
    /**
     * 获取管理员访问令牌 (使用HTTP客户端方式)
     */
    @SneakyThrows
    public String getAdminAccessToken() {

        return keycloakService.getAdminAccessToken();
    }

    /**
     * 在Keycloak中创建用户
     */
    public String createKeycloakUser(String wechatOpenId) {
        String accessToken = getAdminAccessToken();
        String url = keycloakServerUrl + "/admin/realms/" + realm + "/users";
        val keyCloakUser= findKeycloakUserByUserName(wechatOpenId);
        if(keyCloakUser!=null){
            String keycloakUserId=keyCloakUser.get("id").toString();
            updateKeycloakUser(keyCloakUser.get("id").toString(),wechatOpenId);
            return keycloakUserId;
        }
        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
            HttpPost httpPost = new HttpPost(url);
            httpPost.setHeader("Authorization", "Bearer " + accessToken);
            httpPost.setHeader("Content-Type", "application/json");

            Map<String, Object> keycloakUser = getStringObjectMap(wechatOpenId);

            String requestBody = objectMapper.writeValueAsString(keycloakUser);
            httpPost.setEntity(new StringEntity(requestBody, "UTF-8"));
            
            CloseableHttpResponse response = httpClient.execute(httpPost);
            
            if (response.getStatusLine().getStatusCode() == 201) {
                // 从Location头获取用户ID
                String location = response.getFirstHeader("Location").getValue();
                return location.substring(location.lastIndexOf("/") + 1);
            } else {
                String responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
                log.error("创建Keycloak用户失败: {}", responseBody);
                throw new RuntimeException("创建Keycloak用户失败");
            }
        } catch (Exception e) {
            log.error("创建Keycloak用户异常", e);
            throw new RuntimeException("创建Keycloak用户异常", e);
        }
    }

    private static Map<String, Object> getStringObjectMap(String wechatOpenId) {
        Map<String, Object> keycloakUser = new HashMap<>();
        keycloakUser.put("username", wechatOpenId);
        keycloakUser.put("firstName", wechatOpenId);
        keycloakUser.put("lastName", wechatOpenId);
        keycloakUser.put("email", wechatOpenId + "@qq.com");
        keycloakUser.put("enabled", true);
        keycloakUser.put("emailVerified", true);

        // 添加自定义属性
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("wechat_openid", wechatOpenId);
        attributes.put("wechat_nickname", wechatOpenId);
        keycloakUser.put("attributes", attributes);
        return keycloakUser;
    }

    /**
     * 更新Keycloak用户信息
     */
    public void updateKeycloakUser(String keycloakUserId,String wechatOpenId) {
        String accessToken = getAdminAccessToken();
        String url = keycloakServerUrl + "/admin/realms/" + realm + "/users/" + keycloakUserId;

        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
            HttpPut httpPut = new HttpPut(url);
            httpPut.setHeader("Authorization", "Bearer " + accessToken);
            httpPut.setHeader("Content-Type", "application/json");

            Map<String, Object> keycloakUser = new HashMap<>();
            keycloakUser.put("firstName", wechatOpenId);
            keycloakUser.put("lastName", wechatOpenId);
            keycloakUser.put("email", wechatOpenId + "@qq.com");
            keycloakUser.put("enabled", true);
            keycloakUser.put("emailVerified", true);

            // 用户属性
            Map<String, List<String>> attributes = new HashMap<>();
            attributes.put("wechat_openid", Arrays.asList(wechatOpenId));
            attributes.put("wechat_nickname", Arrays.asList(wechatOpenId));
            keycloakUser.put("attributes", attributes);

            String requestBody = objectMapper.writeValueAsString(keycloakUser);
            log.debug("更新Keycloak用户请求: {}", requestBody);
            httpPut.setEntity(new StringEntity(requestBody, "UTF-8"));

            CloseableHttpResponse response = httpClient.execute(httpPut);

            if (response.getStatusLine().getStatusCode() == 204) {
                log.info("成功更新Keycloak用户: {}", keycloakUserId);
            } else {
                String responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
                log.error("更新Keycloak用户失败，状态码: {}, 响应: {}",
                    response.getStatusLine().getStatusCode(), responseBody);
            }
        } catch (Exception e) {
            log.error("更新Keycloak用户异常", e);
        }
    }

    
    /**
     * 根据微信OpenID查找Keycloak用户
     */
    public Map<String, Object> findKeycloakUserByUserName(String username) {
        String accessToken = getAdminAccessToken();
        String url = keycloakServerUrl + "/admin/realms/" + realm + "/users?username="+username;
        
        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
            HttpGet httpGet = new HttpGet(url);
            httpGet.setHeader("Authorization", "Bearer " + accessToken);
            
            CloseableHttpResponse response = httpClient.execute(httpGet);
            String responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
            
            if (response.getStatusLine().getStatusCode() == 200) {
                List<Map<String, Object>> users = objectMapper.readValue(responseBody, List.class);
                if (!users.isEmpty()) {
                    return users.get(0);
                }
            }
        } catch (Exception e) {
            log.error("根据OpenID查找Keycloak用户异常", e);
        }
        return null;
    }



}