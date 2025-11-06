/**
 * @author :liuqiang
 * @date : 2025/10/31
 */

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;

public class KeycloakImpersonationWithInfo {

  private static final String KEYCLOAK_URL = "http://kc.it663.com:8090"; // 你的 Keycloak 服务器地址
  private static final String ADMIN_REALM = "master"; // 管理员 Realm，通常是 master
  private static final String TARGET_REALM = "test1"; // 目标用户所在 Realm
  private static final String CLIENT_ID = "admin-cli"; // 管理客户端 ID
  private static final String CLIENT_SECRET = "nxxW24pvDgjzcTOiYwLaJdy5JAwdcD08"; // 你的 admin-cli 密钥
  private static final String USER_ID_TO_IMPERSONATE = "dfc514a9-ca24-4f8f-9347-f27b859e3cc8"; // 要模拟的用户 ID
  private static final String OPEN_CONNECT_URL =
      KEYCLOAK_URL + "/realms/" + TARGET_REALM + "/protocol/openid-connect/token";
  private static final String ACCOUNT_REDIRECT_URI =
      KEYCLOAK_URL + "/realms/" + TARGET_REALM + "/account";
  private static final String ACCOUNT_INFO_URI =
      KEYCLOAK_URL + "/realms/" + TARGET_REALM + "/account?userProfileMetadata=true";
  private final HttpClient httpClient;
  private final ObjectMapper objectMapper;

  public KeycloakImpersonationWithInfo() {
    CookieManager cookieManager = new CookieManager();
    cookieManager.setCookiePolicy(CookiePolicy.ACCEPT_ALL);
    this.httpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER) // 手动处理重定向，以便捕获 code
        .cookieHandler(cookieManager)
        .build();

    this.objectMapper = new ObjectMapper();
  }

  public static void main(String[] args) {

    String userInfo=getUserInfo();
    System.out.println(userInfo);
  }

  @SneakyThrows
  public static String getUserInfo() {
    KeycloakImpersonationWithInfo impersonator = new KeycloakImpersonationWithInfo();
    // 1. 获取管理员访问令牌
    String adminAccessToken = impersonator.getAdminAccessToken();
    // 2. 执行用户模拟并获取用户信息
    String userInfo = impersonator.performImpersonationAndGetCookie(adminAccessToken);
    return userInfo;
  }

  private String getAdminAccessToken() throws IOException, InterruptedException {
    String tokenUrl = KEYCLOAK_URL + "/realms/" + ADMIN_REALM + "/protocol/openid-connect/token";
    Map<String, String> formData = new HashMap<>();
    formData.put("grant_type", "client_credentials");
    formData.put("client_id", CLIENT_ID);
    formData.put("client_secret", CLIENT_SECRET);
    String requestBody = formData.entrySet()
        .stream()
        .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(
            e.getValue(), StandardCharsets.UTF_8))
        .reduce((p, s) -> p + "&" + s)
        .orElse("");

    HttpRequest request = HttpRequest.newBuilder()
        .uri(URI.create(tokenUrl))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString(requestBody))
        .build();

    HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

    if (response.statusCode() != 200) {
      throw new RuntimeException(
          "Failed to get access token. Status: " + response.statusCode() + ", Body: "
              + response.body());
    }
    JsonNode jsonNode = objectMapper.readTree(response.body());
    return jsonNode.get("access_token").asText();
  }


  /**
   * 执行模拟，并通过访问账户页面来获取模拟用户的会话 Cookie
   *
   * @param adminAccessToken 管理员访问令牌
   * @return 模拟用户的会话 Cookie 字符串
   * @throws IOException
   * @throws InterruptedException
   */
  private String performImpersonationAndGetCookie(String adminAccessToken)
      throws IOException, InterruptedException {
    String impersonateUrl =
        KEYCLOAK_URL + "/admin/realms/" + TARGET_REALM + "/users/" + USER_ID_TO_IMPERSONATE
            + "/impersonation";

    String requestBody = "{\"user\":\"" + USER_ID_TO_IMPERSONATE + "\",\"realm\":\"test1\"}";
    // 第一步：触发模拟
    HttpRequest impersonateRequest = HttpRequest.newBuilder()
        .uri(URI.create(impersonateUrl))
        .header("Authorization", "Bearer " + adminAccessToken)
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(requestBody))
        .build();
    HttpResponse<String> impersonateResponse = httpClient.send(impersonateRequest,
        HttpResponse.BodyHandlers.ofString());
    JsonNode jsonNode = objectMapper.readTree(impersonateResponse.body());
    String redirectUrl = jsonNode.get("redirect").asText(); // Keycloak 返回的重定向 URL
    // 从响应头中获取 Set-Cookie
    String sessionCookie = getSessionCookie(impersonateResponse);
    HttpRequest accountRequest = HttpRequest.newBuilder()
        .header("Cookie", sessionCookie)
        .uri(URI.create(redirectUrl)) // 使用 Keycloak 返回的重定向 URL
        .GET()
        .build();
    HttpResponse<String> accountResponse = httpClient.send(accountRequest,
        HttpResponse.BodyHandlers.ofString());
    sessionCookie = getSessionCookie(accountResponse);
    String codeVerifier = generateCodeVerifier();
    String codeChallenge = generateCodeChallenge(codeVerifier);
    String authUrl = buildAuthorizationUrl(codeChallenge);

    HttpRequest personAuthRequest = HttpRequest.newBuilder()
        .header("Cookie", sessionCookie)
        .uri(URI.create(authUrl)) // 使用 Keycloak 返回的重定向 URL
        .GET()
        .build();
    HttpResponse<String> personAuthResponse = httpClient.send(personAuthRequest,
        HttpResponse.BodyHandlers.ofString());
    sessionCookie = getSessionCookie(personAuthResponse);
    String stateUrl = personAuthResponse.headers().firstValue("location").orElse(null);
    if (stateUrl != null) {
      // 继续请求
      HttpRequest stateRequest = HttpRequest.newBuilder()
          .header("Cookie", sessionCookie)
          .uri(URI.create(stateUrl)) // 使用 Keycloak 返回的重定向 URL
          .GET()
          .build();
      HttpResponse<String> stateResponse = httpClient.send(stateRequest,
          HttpResponse.BodyHandlers.ofString());
      sessionCookie = getSessionCookie(stateResponse);
      // 获取code
      String code = stateUrl.split("code=")[1].split("&")[0];
      Map<String, String> formData = new HashMap<>();
      formData.put("code", code);
      formData.put("grant_type", "authorization_code");
      formData.put("client_id", "account-console");
      formData.put("code_verifier", codeVerifier);
      formData.put("redirect_uri", ACCOUNT_REDIRECT_URI);
      requestBody = formData.entrySet()
          .stream()
          .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(
              e.getValue(), StandardCharsets.UTF_8))
          .reduce((p, s) -> p + "&" + s)
          .orElse("");

      HttpRequest openConnectRequest = HttpRequest.newBuilder()
          .uri(URI.create(OPEN_CONNECT_URL))
          .headers("Content-Type", "application/x-www-form-urlencoded", "Cookie", sessionCookie)
          .POST(HttpRequest.BodyPublishers.ofString(requestBody))
          .build();
      HttpResponse<String> openConnectResponse = httpClient.send(openConnectRequest,
          HttpResponse.BodyHandlers.ofString());
      jsonNode = objectMapper.readTree(openConnectResponse.body());
      String perSonAccessToken = jsonNode.get("access_token").asText();
      HttpRequest personInfoRequest = HttpRequest.newBuilder()
          .header("Authorization", "Bearer " + perSonAccessToken)
          .header("Content-Type", "application/json")
          .headers("Cookie", sessionCookie)
          .uri(URI.create(ACCOUNT_INFO_URI)) // 使用 Keycloak 返回的重定向 URL
          .build();
      HttpResponse<String> personInfoResponse = httpClient.send(personInfoRequest,
          HttpResponse.BodyHandlers.ofString());
      return personInfoResponse.body();
    }
    return null;
  }

  private static String getSessionCookie(HttpResponse<String> response) {
    List<String> cookieHeaders;
    String sessionCookie;
    cookieHeaders = response.headers().map().get("set-cookie");
    if (cookieHeaders != null) {
      sessionCookie = String.join("; ", cookieHeaders.stream()
          .map(header -> header.split(";")[0]) // 取 Cookie 名值对部分
          .toArray(String[]::new));
      return sessionCookie;
    } else {
      return null;
    }
  }

  /**
   * 生成Code Verifier
   */
  private String generateCodeVerifier() {
    SecureRandom random = new SecureRandom();
    byte[] bytes = new byte[64];
    random.nextBytes(bytes);

    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(bytes);
  }

  /**
   * 生成Code Challenge
   */
  private String generateCodeChallenge(String codeVerifier) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(codeVerifier.getBytes(StandardCharsets.UTF_8));

      return Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(hash);
    } catch (Exception e) {
      throw new RuntimeException("生成Code Challenge失败", e);
    }
  }


  /*
   * 构建授权请求URL
   */
  private String buildAuthorizationUrl(String codeChallenge) {
    String state = UUID.randomUUID().toString();
    return KEYCLOAK_URL + "/realms/test1/protocol/openid-connect/auth" +
        "?response_type=code" +
        "&client_id=account-console" +
        "&redirect_uri=" + java.net.URLEncoder.encode(KEYCLOAK_URL + "/realms/test1/account",
        StandardCharsets.UTF_8) +
        "&code_challenge=" + codeChallenge +
        "&code_challenge_method=S256" +
        "&state=" + state +
        "&scope=openid";
  }
}