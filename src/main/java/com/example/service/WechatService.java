package com.example.service;

import com.alibaba.fastjson2.JSON;
import com.example.controller.QRLoginController;
import com.example.dto.WechatAccessToken;
import com.example.dto.WechatUserInfo;
import com.fasterxml.jackson.databind.ObjectMapper;
import javax.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.time.Instant;

@Service
@Slf4j
public class WechatService implements org.springframework.context.ApplicationContextAware {

  @Value("${wechat.app-id:demo_app_id}")
  private String appId;

  @Value("${wechat.app-secret:demo_app_secret}")
  private String appSecret;

  private final ObjectMapper objectMapper = new ObjectMapper();

  private org.springframework.context.ApplicationContext applicationContext;

  /**
   * 获取微信授权URL（智能登录版本） 使用snsapi_userinfo scope，可以获取用户详细信息
   */
  public String getAuthUrl(String redirectUri, String state) {
    return String.format(
        "https://open.weixin.qq.com/connect/oauth2/authorize?appid=%s&redirect_uri=%s&response_type=code&scope=snsapi_userinfo&state=%s#wechat_redirect",
        appId, redirectUri, state);
  }


  /**
   * 获取微信公众号直接关注URL（强制显示公众号页面） 这个方法专门用于生成直接跳转到公众号页面的URL
   */
  public String getDirectSubscribeUrl(String redirectUri, String state) {
    // 使用特殊参数组合，确保用户扫码后直接看到公众号页面
    // 而不是先进入一个中间的授权确认页面
    return String.format(
        "https://open.weixin.qq.com/connect/oauth2/authorize?appid=%s&redirect_uri=%s&response_type=code&scope=snsapi_base&state=%s&connect_redirect=1&uin=&key=&#wechat_redirect",
        appId, redirectUri, state);
  }

  /**
   * 通过code获取access_token
   */
  public WechatAccessToken getAccessToken(String code) {
    String url = String.format(
        "https://api.weixin.qq.com/sns/oauth2/access_token?appid=%s&secret=%s&code=%s&grant_type=authorization_code",
        appId, appSecret, code);

    try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
      HttpGet httpGet = new HttpGet(url);
      CloseableHttpResponse response = httpClient.execute(httpGet);
      String responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
      log.info("获取access_token响应: {}", responseBody);

      return objectMapper.readValue(responseBody, WechatAccessToken.class);
    } catch (Exception e) {
      log.error("获取access_token失败", e);
      throw new RuntimeException("获取微信access_token失败", e);
    }
  }

  /**
   * 获取用户信息
   */
  public WechatUserInfo getUserInfo(String accessToken, String openId) {
    String url = String.format(
        "https://api.weixin.qq.com/sns/userinfo?access_token=%s&openid=%s&lang=zh_CN", accessToken,
        openId);

    try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
      HttpGet httpGet = new HttpGet(url);
      CloseableHttpResponse response = httpClient.execute(httpGet);
      String responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
      log.info("获取用户信息响应: {}", responseBody);
      WechatUserInfo wechatUserInfo = JSON.parseObject(responseBody, WechatUserInfo.class);
      return wechatUserInfo;
    } catch (Exception e) {
      log.error("获取用户信息失败", e);
      throw new RuntimeException("获取微信用户信息失败", e);
    }
  }

  /**
   * 获取用户信息并检查关注状态
   */
  public WechatUserInfo getUserInfoWithSubscriptionCheck(String accessToken, String openId) {
    WechatUserInfo userInfo = getUserInfo(accessToken, openId);

    // 检查用户是否关注公众号
    boolean isSubscribed = isUserSubscribed(openId);
    userInfo.setSubscribe(isSubscribed ? 1 : 0);

    log.info("用户 {} 关注状态: {}", openId, isSubscribed ? "已关注" : "未关注");
    return userInfo;
  }

  /**
   * 检查用户是否关注公众号
   */
  public boolean isUserSubscribed(String openId) {
    try {
      // 这里需要使用公众号的access_token，不是网页授权的access_token
      String accessToken = getPublicAccountAccessToken();
      String url = String.format(
          "https://api.weixin.qq.com/cgi-bin/user/info?access_token=%s&openid=%s&lang=zh_CN",
          accessToken, openId);

      try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
        HttpGet httpGet = new HttpGet(url);
        CloseableHttpResponse response = httpClient.execute(httpGet);
        String responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
        log.info("检查关注状态响应: {}", responseBody);

        // 检查是否有错误码
        com.alibaba.fastjson2.JSONObject jsonResponse = JSON.parseObject(responseBody);
        if (jsonResponse.containsKey("errcode")) {
          int errCode = jsonResponse.getIntValue("errcode");
          String errMsg = jsonResponse.getString("errmsg");
          if (errCode == 40164) {
            log.error("IP白名单错误: {}", errMsg);
            // IP白名单问题时，暂时返回false，避免阻塞用户流程
            return false;
          } else if (errCode == 40013) {
            log.warn("用户未关注公众号: {}", openId);
            return false;
          } else if (errCode != 0) {
            log.error("检查关注状态失败，错误码: {}, 错误信息: {}", errCode, errMsg);
            return false;
          }
        }

        WechatUserInfo wechatUserInfo = JSON.parseObject(responseBody, WechatUserInfo.class);
        return wechatUserInfo.getSubscribe() != null && wechatUserInfo.getSubscribe() == 1;
      }
    } catch (Exception e) {
      log.error("检查用户关注状态失败", e);
      // 发生异常时返回false，避免阻塞用户流程
      return false;
    }
  }

  /**
   * 处理微信消息
   */
  public String processMessage(String xmlData) {
    try {
      log.info("收到微信消息，原始XML: {}", xmlData);

      // 解析XML消息
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      DocumentBuilder builder = factory.newDocumentBuilder();
      Document doc = builder.parse(new ByteArrayInputStream(xmlData.getBytes("UTF-8")));

      Element root = doc.getDocumentElement();
      String msgType = getElementValue(root, "MsgType");
      String fromUser = getElementValue(root, "FromUserName");
      String toUser = getElementValue(root, "ToUserName");

      log.info("收到消息类型: {}, 来自用户: {}", msgType, fromUser);

      // 根据消息类型处理
      switch (msgType) {
        case "text":
          String content = getElementValue(root, "Content");
          return handleTextMessage(fromUser, toUser, content);
        case "event":
          String event = getElementValue(root, "Event");
          String eventKey = getElementValue(root, "EventKey"); // 获取事件KEY

          // 对于关注事件，尝试从XML中提取更多信息
          if ("subscribe".equals(event)) {
            log.info("收到关注事件，尝试从XML中提取用户信息");
            WechatUserInfo userInfoFromXML = extractUserInfoFromSubscribeXML(root, fromUser);
            return handleEventMessageWithUserInfo(fromUser, toUser, event, eventKey,
                userInfoFromXML);
          } else {
            log.info("收到事件: {}, EventKey: {}", event, eventKey);
            return handleEventMessage(fromUser, toUser, event, eventKey);
          }
        default:
          return createTextResponse(fromUser, toUser, "感谢您的消息！");
      }
    } catch (Exception e) {
      log.error("处理微信消息失败", e);
      return "success";
    }
  }

  /**
   * 处理文本消息
   */
  private String handleTextMessage(String fromUser, String toUser, String content) {
    String responseContent;

    if ("你好".equals(content) || "hello".equalsIgnoreCase(content)) {
      responseContent = "您好！欢迎关注我们的公众号！\n" + "🔐 发送\"登录\"获取登录链接\n"
          + "❓ 发送\"帮助\"查看更多功能";
    } else if ("帮助".equals(content) || "help".equalsIgnoreCase(content)) {
      responseContent =
          "📋 可用功能：\n" + "1️⃣ 你好 - 问候\n" + "2️⃣ 帮助 - 查看帮助信息\n" + "3️⃣ 登录 - 获取登录链接\n"
              + "4️⃣ 绑定 - 绑定账户\n" + "5️⃣ 状态 - 查看关注状态";
    } else if ("登录".equals(content)) {
      responseContent = "🔗 请点击以下链接进行登录：\n" + "http://114.67.236.202/wechat/login\n\n"
          + "💡 提示：登录需要先关注本公众号哦！";
    } else if ("绑定".equals(content)) {
      responseContent = "🔗 账户绑定链接：\n" + "http://114.67.236.202/wechat/login\n\n"
          + "📝 通过此链接可以绑定您的微信账户到我们的系统";
    } else if ("状态".equals(content)) {
      boolean isSubscribed = isUserSubscribed(fromUser);
      responseContent =
          "📊 您的状态：\n" + "关注状态：" + (isSubscribed ? "✅ 已关注" : "❌ 未关注") + "\n"
              + "OpenID：" + fromUser.substring(0, 8) + "***";
    } else {
      responseContent =
          "💬 收到您的消息：" + content + "\n\n" + "如需帮助，请发送 \"帮助\" 查看可用功能";
    }

    return createTextResponse(fromUser, toUser, responseContent);
  }

  /**
   * 处理带用户信息的事件消息（专门用于关注事件）
   */
  private String handleEventMessageWithUserInfo(String fromUser, String toUser, String event,
      String eventKey, WechatUserInfo userInfoFromXML) {
    String responseContent;

    switch (event) {
      case "subscribe":
        // 检查是否是扫描带参数二维码关注
        if (eventKey != null && eventKey.startsWith("qrscene_")) {
          String sceneStr = eventKey.substring(8); // 去掉 "qrscene_" 前缀
          log.info("用户通过扫描带参数二维码关注，场景参数: {}, 用户: {}", sceneStr, fromUser);

          responseContent = "🎉 欢迎关注我们的公众号！\n\n" + "✅ 关注成功！正在为您自动登录...\n"
              + "🚀 请返回浏览器，页面将自动跳转到您的用户信息页面\n\n" + "感谢您的关注！";

          // 处理带参数的关注事件，传入从XML获取的用户信息
          handleParameterSubscribeEventWithUserInfo(fromUser, sceneStr, userInfoFromXML);
        } else {
          responseContent = "🎉 欢迎关注我们的公众号！\n\n" + "✅ 您的账户正在自动注册中...\n"
              + "🔐 注册完成后可使用登录功能\n\n" + "感谢您的关注，我们将为您提供便捷的服务！";

          // 处理普通关注事件，传入从XML获取的用户信息
          handleNewSubscriberWithUserInfo(fromUser, userInfoFromXML);
        }

        break;

      default:
        responseContent = "🙏 感谢您的关注！\n发送 \"帮助\" 查看可用功能。";
    }

    return createTextResponse(fromUser, toUser, responseContent);
  }

  /**
   * 处理事件消息
   */
  private String handleEventMessage(String fromUser, String toUser, String event, String eventKey) {
    String responseContent;

    switch (event) {
      case "subscribe":
        // 检查是否是扫描带参数二维码关注
        if (eventKey != null && eventKey.startsWith("qrscene_")) {
          String sceneStr = eventKey.substring(8); // 去掉 "qrscene_" 前缀
          log.info("用户通过扫描带参数二维码关注，场景参数: {}, 用户: {}", sceneStr, fromUser);

          responseContent = "🎉 欢迎关注我们的公众号！\n\n" + "✅ 检测到您是通过扫码关注的\n"
              + "🔐 正在为您自动完成登录...\n\n" + "感谢您的关注！";

          // 处理带参数的关注事件
          handleParameterSubscribeEvent(fromUser, sceneStr);
        } else {
          responseContent = "🎉 欢迎关注我们的公众号！\n\n" + "✅ 您的账户正在自动注册中...\n"
              + "🔐 注册完成后可使用登录功能\n\n" + "感谢您的关注，我们将为您提供便捷的服务！";

          // 处理普通关注事件 - 执行完整的自动注册流程
          // 传递eventKey以便检查是否有登录相关的场景参数
          handleNewSubscriberWithAutoRegister(fromUser);
        }
        break;

      case "SCAN":
        // 已关注用户扫描带参数二维码事件
        if (eventKey != null) {
          log.info("已关注用户扫描带参数二维码，场景参数: {}, 用户: {}", eventKey, fromUser);

          responseContent =
              "✅ 扫码成功！\n" + "🔐 正在为您完成登录...\n\n" + "请稍候，即将跳转到登录页面。";

          // 处理已关注用户的扫码事件
          handleParameterScanEvent(fromUser, eventKey);
        } else {
          responseContent =
              "✅ 扫码成功！\n感谢您关注我们的公众号！\n\n" + "现在您可以使用我们的登录服务了。";
        }
        break;

      case "unsubscribe":
        log.info("用户取消关注: {}", fromUser);
        return "success"; // 取消关注不需要回复

      default:
        responseContent = "🙏 感谢您的关注！\n发送 \"帮助\" 查看可用功能。";
    }

    return createTextResponse(fromUser, toUser, responseContent);
  }

  /**
   * 处理带参数的关注事件（新用户通过扫码关注）
   */
  private void handleParameterSubscribeEvent(String openId, String sceneStr) {
    try {
      UserService userService = getApplicationContext().getBean(UserService.class);

      userService.autoRegisterUser(openId);

      // 3. 如果是登录相关的场景参数，更新登录状态
      if (sceneStr.startsWith("login_")) {
        String loginId = sceneStr.substring(6); // 去掉 "login_" 前缀

        // 创建包含用户信息的数据对象
        java.util.Map<String, Object> userData = new java.util.HashMap<>();
        userData.put("openId", openId);
        userData.put("user", null);
        userData.put("source", "parameter_qr_subscribe");
        userData.put("timestamp", System.currentTimeMillis());
        userData.put("needWebAuth", true); // 标记需要网页授权获取完整信息
        userData.put("redirectTo", "/user/profile");

        updateLoginStatus(loginId, openId, "subscribed_and_registered", userData);
        log.info("更新登录状态: loginId={}, openId={}, status=subscribed_and_registered", loginId,
            openId);
      }

    } catch (Exception e) {
      log.error("处理带参数关注事件失败: openId={}, sceneStr={}", openId, sceneStr, e);
    }
  }


  /**
   * 处理已关注用户的扫码事件
   */
  private void handleParameterScanEvent(String openId, String sceneStr) {
    try {
      log.info("处理已关注用户扫码事件: openId={}, sceneStr={}", openId, sceneStr);

      // 如果是登录相关的场景参数，获取用户信息并完成登录
      if (sceneStr.startsWith("login_")) {
        String loginId = sceneStr.substring(6); // 去掉 "login_" 前缀

        // 获取或更新用户信息
        com.example.service.UserService userService = getApplicationContext().getBean(
            com.example.service.UserService.class);

        WechatUserInfo userInfo = getUserInfoFromPublicAPI(openId);
        if (userInfo != null) {
          String keyCloakUserId= userService.autoRegisterUser(openId);
          log.info("已关注用户补充注册完成: {}", openId);
          // 创建包含用户信息的数据对象，用于跳转到用户信息页面
          java.util.Map<String, Object> userData = new java.util.HashMap<>();
          userData.put("openId", openId);
          userData.put("keyCloakUserId", keyCloakUserId);
          userData.put("user", userInfo);
          userData.put("source", "parameter_qr_scan");
          userData.put("timestamp", System.currentTimeMillis());
          userData.put("redirectTo", "/user/profile"); // 指定跳转到用户信息页面
          updateLoginStatus(loginId, openId, "scanned_and_login", userData);
          log.info("更新登录状态: loginId={}, openId={}, status=scanned_and_login", loginId, openId);
        } else {
          log.error("无法获取用户信息: {}", openId);
        }
      }

    } catch (Exception e) {
      log.error("处理已关注用户扫码事件失败: openId={}, sceneStr={}", openId, sceneStr, e);
    }
  }


  /**
   * 更新登录状态（通过QRLoginController）- 支持自定义用户数据
   */
  private void updateLoginStatus(String loginId, String openId, String status,
      java.util.Map<String, Object> customUserData) {
    try {
      // 创建用户数据Map
      java.util.Map<String, Object> userData = new java.util.HashMap<>();
      userData.put("openId", openId);
      userData.put("source", "parameter_qr_scan");
      userData.put("timestamp", System.currentTimeMillis());

      // 如果有自定义数据，合并进去
      if (customUserData != null) {
        userData.putAll(customUserData);
      }

      // 调用静态方法更新状态
      com.example.controller.QRLoginController.updateQRCodeStatus(loginId, status, userData);
      log.info("成功更新登录状态: loginId={}, status={}", loginId, status);

    } catch (Exception e) {
      log.error("更新登录状态失败: loginId={}, status={}", loginId, status, e);
    }
  }

  /**
   * 创建文本回复消息
   */
  private String createTextResponse(String fromUser, String toUser, String content) {
    long timestamp = Instant.now().getEpochSecond();

    return String.format("<xml>" + "<ToUserName><![CDATA[%s]]></ToUserName>"
            + "<FromUserName><![CDATA[%s]]></FromUserName>" + "<CreateTime>%d</CreateTime>"
            + "<MsgType><![CDATA[text]]></MsgType>" + "<Content><![CDATA[%s]]></Content>" + "</xml>",
        fromUser, toUser, timestamp, content);
  }

  /**
   * 获取XML元素值
   */
  private String getElementValue(Element parent, String tagName) {
    try {
      return parent.getElementsByTagName(tagName).item(0).getTextContent();
    } catch (Exception e) {
      return "";
    }
  }

  /**
   * 从关注事件的XML中提取用户信息 注意：关注事件的XML通常只包含基本信息，详细信息需要通过API获取
   */
  private WechatUserInfo extractUserInfoFromSubscribeXML(Element root, String openId) {
    try {
      log.info("尝试从关注事件XML中提取用户信息");

      WechatUserInfo userInfo = new WechatUserInfo();
      userInfo.setOpenId(openId);
      userInfo.setSubscribe(1); // 关注事件说明用户已关注

      // 尝试获取XML中可能包含的其他信息
      // 注意：标准的关注事件XML通常不包含用户详细信息
      // 但我们可以尝试获取一些可能存在的字段

      String nickname = getElementValue(root, "Nickname");
      if (nickname != null && !nickname.isEmpty()) {
        userInfo.setNickname(nickname);
        log.info("从XML中获取到昵称: {}", nickname);
      }

      String headImgUrl = getElementValue(root, "HeadImgUrl");
      if (headImgUrl != null && !headImgUrl.isEmpty()) {
        userInfo.setAvatarUrl(headImgUrl);
        log.info("从XML中获取到头像URL: {}", headImgUrl);
      }

      // 记录XML结构以便调试
      log.info("关注事件XML结构分析完成，openId: {}", openId);

      return userInfo;

    } catch (Exception e) {
      log.error("从关注事件XML中提取用户信息失败", e);
      // 返回基本信息
      WechatUserInfo basicInfo = new WechatUserInfo();
      basicInfo.setOpenId(openId);
      basicInfo.setSubscribe(1);
      return basicInfo;
    }
  }

  /**
   * 生成带参数的公众号关注二维码（推荐方式） 用户扫码后直接跳转到公众号主页，可以直接关注
   *
   * @param sceneStr      场景参数，用于追踪用户来源（如：login_12345）
   * @param expireSeconds 有效期（秒），最大30天，默认30天
   * @return 二维码图片URL
   */
  public String generateParameterQRCode(String sceneStr, Integer expireSeconds) {
    String accessToken = getPublicAccountAccessToken();
    String url = String.format("https://api.weixin.qq.com/cgi-bin/qrcode/create?access_token=%s",
        accessToken);

    // 默认30天有效期
    final int finalExpireSeconds =
        (expireSeconds == null || expireSeconds <= 0) ? 2592000 : expireSeconds;
    final String finalSceneStr = sceneStr;

    // 创建带字符串参数的临时二维码
    String requestBody = JSON.toJSONString(new Object() {
      public final int expire_seconds = finalExpireSeconds;
      public final String action_name = "QR_STR_SCENE";
      public final Object action_info = new Object() {
        public final Object scene = new Object() {
          public final String scene_str = finalSceneStr; // 使用字符串参数，更灵活
        };
      };
    });

    try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
      org.apache.http.client.methods.HttpPost httpPost = new org.apache.http.client.methods.HttpPost(
          url);
      httpPost.setHeader("Content-Type", "application/json");
      httpPost.setEntity(new org.apache.http.entity.StringEntity(requestBody, "UTF-8"));

      CloseableHttpResponse response = httpClient.execute(httpPost);
      String responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
      log.info("生成带参数二维码响应: {}", responseBody);

      com.alibaba.fastjson2.JSONObject jsonResponse = JSON.parseObject(responseBody);

      // 检查是否有错误
      if (jsonResponse.containsKey("errcode")) {
        int errCode = jsonResponse.getIntValue("errcode");
        String errMsg = jsonResponse.getString("errmsg");
        log.error("生成二维码失败，错误码: {}, 错误信息: {}", errCode, errMsg);
        throw new RuntimeException("生成二维码失败: " + errMsg);
      }

      String ticket = jsonResponse.getString("ticket");
      if (ticket == null || ticket.isEmpty()) {
        throw new RuntimeException("生成二维码失败，未获取到ticket");
      }

      // 返回二维码图片URL
      String qrImageUrl = String.format("https://mp.weixin.qq.com/cgi-bin/showqrcode?ticket=%s",
          ticket);
      log.info("生成带参数二维码成功，场景参数: {}, 图片URL: {}", sceneStr, qrImageUrl);

      return qrImageUrl;
    } catch (Exception e) {
      log.error("生成带参数二维码失败", e);
      throw new RuntimeException("生成带参数二维码失败: " + e.getMessage(), e);
    }
  }

  /**
   * 生成登录专用的带参数二维码
   *
   * @param loginId 登录会话ID，用于标识此次登录请求
   * @return 二维码图片URL
   */
  public String generateLoginQRCode(String loginId) {
    String sceneStr = "login_" + loginId;
    return generateParameterQRCode(sceneStr, 300); // 5分钟有效期
  }

  /**
   * 生成关注引导二维码（兼容旧方法）
   */
  public String generateSubscribeQRCode() {
    String sceneStr = "subscribe_" + System.currentTimeMillis();
    return generateParameterQRCode(sceneStr, 604800); // 7天有效期
  }


  /**
   * 创建关注引导页面内容
   */
  public String createSubscribeGuidePage(String openId, String redirectUrl) {
    boolean isSubscribed = isUserSubscribed(openId);

    if (isSubscribed) {
      return String.format("<html><head><meta charset='UTF-8'><title>登录成功</title></head>"
          + "<body style='text-align:center; padding:50px;'>" + "<h2>✅ 感谢您的关注！</h2>"
          + "<p>您已关注我们的公众号，正在跳转...</p>"
          + "<script>setTimeout(function(){window.location.href='%s';}, 2000);</script>"
          + "</body></html>", redirectUrl);
    } else {
      String qrCodeUrl = generateSubscribeQRCode();
      return String.format("<html><head><meta charset='UTF-8'><title>关注公众号</title></head>"
          + "<body style='text-align:center; padding:50px;'>" + "<h2>🔔 请先关注我们的公众号</h2>"
          + "<p>为了给您提供更好的服务，请先关注我们的公众号</p>"
          + "<img src='%s' alt='关注二维码' style='width:200px;height:200px;margin:20px;'/>"
          + "<p>扫描上方二维码关注公众号</p>"
          + "<p>关注后请<a href='javascript:location.reload()'>刷新页面</a>继续登录</p>"
          + "<div style='margin-top:30px;'>"
          + "<button onclick='checkSubscription()' style='padding:10px 20px; background:#1aad19; color:white; border:none; border-radius:5px;'>我已关注，继续登录</button>"
          + "</div>" + "<script>" + "function checkSubscription() {"
          + "  fetch('/wechat/check-subscription?openId=%s')"
          + "    .then(response => response.json())" + "    .then(data => {"
          + "      if (data.subscribed) {" + "        window.location.href = '%s';"
          + "      } else {" + "        alert('检测到您还未关注公众号，请先关注后再试');" + "      }"
          + "    });" + "}" + "</script>" + "</body></html>", qrCodeUrl, openId, redirectUrl);
    }
  }

  /**
   * 获取公众号access_token
   */
  private String getPublicAccountAccessToken() {
    String url = String.format(
        "https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential&appid=%s&secret=%s",
        appId, appSecret);

    try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
      HttpGet httpGet = new HttpGet(url);
      CloseableHttpResponse response = httpClient.execute(httpGet);
      String responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
      log.info("获取公众号access_token响应: {}", responseBody);

      // 检查是否有错误码
      com.alibaba.fastjson2.JSONObject jsonResponse = JSON.parseObject(responseBody);
      if (jsonResponse.containsKey("errcode")) {
        int errCode = jsonResponse.getIntValue("errcode");
        String errMsg = jsonResponse.getString("errmsg");

        if (errCode == 40164) {
          log.error("IP白名单错误: {}", errMsg);
          throw new RuntimeException(
              "服务器IP未在微信公众平台白名单中，请联系管理员添加IP: " + errMsg);
        } else if (errCode != 0) {
          log.error("获取access_token失败，错误码: {}, 错误信息: {}", errCode, errMsg);
          throw new RuntimeException("获取微信access_token失败: " + errMsg);
        }
      }

      WechatAccessToken tokenResponse = objectMapper.readValue(responseBody,
          WechatAccessToken.class);
      if (tokenResponse.getAccessToken() == null) {
        throw new RuntimeException("获取access_token失败，响应中没有access_token字段");
      }

      return tokenResponse.getAccessToken();
    } catch (Exception e) {
      log.error("获取公众号access_token失败", e);
      throw new RuntimeException("获取公众号access_token失败: " + e.getMessage(), e);
    }
  }

  /**
   * 处理新关注用户，自动注册（基本流程）
   */
  private void handleNewSubscriberWithAutoRegister(String openId) {
    try {
      log.info("处理新关注用户，开始基本注册流程: {}", openId);

      // 2. 执行用户注册流程
      com.example.service.UserService userService = getApplicationContext().getBean(
          com.example.service.UserService.class);
      userService.autoRegisterUser(openId);
      // 3. 尝试从ThreadLocal中获取loginId
      String loginId = com.example.controller.QRLoginController.getCurrentLoginId();
      if (loginId != null) {
        log.info("从ThreadLocal中获取到loginId: {}", loginId);

        // 创建包含用户信息的数据对象
        java.util.Map<String, Object> userData = new java.util.HashMap<>();
        userData.put("openId", openId);
        userData.put("source", "new_subscriber_with_threadlocal");
        userData.put("timestamp", System.currentTimeMillis());
        userData.put("redirectTo", "/user/profile");

        // 更新登录状态
        updateLoginStatus(loginId, openId, "subscribed_and_registered", userData);
        log.info(
            "使用ThreadLocal中的loginId更新登录状态: loginId={}, openId={}, status=subscribed_and_registered",
            loginId, openId);
      } else {
        // 没有ThreadLocal中的loginId，尝试查找最近的等待中登录会话
        String recentLoginId = findRecentPendingLoginSession(openId);
        if (recentLoginId != null) {
          log.info("找到最近的等待中登录会话: {}", recentLoginId);

          // 创建包含用户信息的数据对象
          java.util.Map<String, Object> userData = new java.util.HashMap<>();
          userData.put("openId", openId);
          userData.put("source", "new_subscriber_recent_match");
          userData.put("timestamp", System.currentTimeMillis());
          userData.put("redirectTo", "/user/profile");

          // 更新登录状态
          updateLoginStatus(recentLoginId, openId, "subscribed_and_registered", userData);
          log.info(
              "使用最近登录会话更新状态: loginId={}, openId={}, status=subscribed_and_registered",
              recentLoginId, openId);
        } else {
          log.info("没有找到相关的登录会话，仅完成用户注册: openId={}", openId);
        }
      }

    } catch (Exception e) {
      log.error("处理新关注用户基本注册失败: {}", openId, e);
    }
  }


  /**
   * 查找最近的等待中登录会话
   */
  private String findRecentPendingLoginSession(String openId) {
    try {
      log.debug("查找最近的等待中登录会话: openId={}", openId);

      // 通过QRLoginController查找最近的等待中登录会话
      String recentQrId = com.example.controller.QRLoginController.findRecentPendingLoginSession();

      if (recentQrId != null) {
        log.info("找到最近的等待中登录会话: qrId={}, openId={}", recentQrId, openId);
        return recentQrId;
      }

      log.debug("未找到最近的等待中登录会话: openId={}", openId);
      return null;

    } catch (Exception e) {
      log.error("查找最近登录会话失败: openId={}", openId, e);
      return null;
    }
  }


  /**
   * 从公众号API获取用户信息 注意：这个方法只能获取已关注用户的信息
   */
  private WechatUserInfo getUserInfoFromPublicAPI(String openId) {
    try {
      String accessToken = getPublicAccountAccessToken();
      String url = String.format(
          "https://api.weixin.qq.com/cgi-bin/user/info?access_token=%s&openid=%s&lang=zh_CN",
          accessToken, openId);

      try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
        HttpGet httpGet = new HttpGet(url);
        CloseableHttpResponse response = httpClient.execute(httpGet);
        String responseBody = EntityUtils.toString(response.getEntity(), "UTF-8");
        log.info("从公众号API获取用户信息响应: {}", responseBody);

        if (response.getStatusLine().getStatusCode() == 200) {
          com.alibaba.fastjson2.JSONObject jsonResponse = JSON.parseObject(responseBody);

          // 检查是否有错误
          if (jsonResponse.containsKey("errcode")) {
            int errCode = jsonResponse.getIntValue("errcode");
            String errMsg = jsonResponse.getString("errmsg");

            if (errCode == 40013) {
              log.warn("用户未关注公众号，无法获取详细信息: {}", openId);
              // 创建基本的用户信息对象
              WechatUserInfo basicUserInfo = new WechatUserInfo();
              basicUserInfo.setOpenId(openId);
              basicUserInfo.setSubscribe(0); // 未关注
              basicUserInfo.setNickname("微信用户"); // 默认昵称
              return basicUserInfo;
            } else {
              log.error("获取用户信息失败，错误码: {}, 错误信息: {}", errCode, errMsg);
              return null;
            }
          }

          // 成功获取用户信息
          WechatUserInfo userInfo = new WechatUserInfo();
          userInfo.setOpenId(jsonResponse.getString("openid"));
          userInfo.setNickname(jsonResponse.getString("nickname"));
          userInfo.setSex(jsonResponse.getInteger("sex"));
          userInfo.setLanguage(jsonResponse.getString("language"));
          userInfo.setCity(jsonResponse.getString("city"));
          userInfo.setProvince(jsonResponse.getString("province"));
          userInfo.setCountry(jsonResponse.getString("country"));
          userInfo.setAvatarUrl(jsonResponse.getString("headimgurl"));
          userInfo.setSubscribe(1); // 已关注

          log.info("成功获取用户详细信息: openId={}, nickname={}", openId, userInfo.getNickname());
          return userInfo;
        }
      }
    } catch (Exception e) {
      log.error("从公众号API获取用户信息失败: openId={}", openId, e);
    }

    // 如果获取失败，返回基本信息
    log.warn("无法获取用户详细信息，返回基本信息: {}", openId);
    WechatUserInfo basicUserInfo = new WechatUserInfo();
    basicUserInfo.setOpenId(openId);
    basicUserInfo.setSubscribe(1); // 假设已关注（因为触发了关注事件）
    basicUserInfo.setNickname("微信用户"); // 默认昵称
    return basicUserInfo;
  }

  /**
   * 创建基本的用户信息对象（当无法获取详细信息时使用）
   */
  private WechatUserInfo createBasicUserInfo(String openId, boolean isSubscribed) {
    WechatUserInfo userInfo = new WechatUserInfo();
    userInfo.setOpenId(openId);
    userInfo.setSubscribe(isSubscribed ? 1 : 0);
    userInfo.setNickname("微信用户"); // 默认昵称
    userInfo.setLanguage("zh_CN");
    userInfo.setCountry("中国");
    return userInfo;
  }

  /**
   * 处理带参数的关注事件（使用XML中的用户信息）
   */
  private void handleParameterSubscribeEventWithUserInfo(String openId, String sceneStr,
      WechatUserInfo userInfoFromXML) {
    try {
      log.info("处理带参数关注事件（使用XML用户信息）: openId={}, sceneStr={}", openId, sceneStr);

      // 1. 优先使用XML中的信息，然后通过API补充
      WechatUserInfo completeUserInfo = getCompleteUserInfo(openId, userInfoFromXML);

      // 2. 执行用户注册流程
      com.example.service.UserService userService = getApplicationContext().getBean(
          com.example.service.UserService.class);
      com.example.entity.User registeredUser;
      userService.autoRegisterUser(openId);

      // 3. 如果是登录相关的场景参数，更新登录状态并准备跳转到用户信息页面
      if (sceneStr.startsWith("login_")) {
        String loginId = sceneStr.substring(6); // 去掉 "login_" 前缀

        java.util.Map<String, Object> userData = new java.util.HashMap<>();
        userData.put("openId", openId);
        userData.put("source", "parameter_qr_subscribe_with_xml");
        userData.put("timestamp", System.currentTimeMillis());
        userData.put("redirectTo", "/user/profile");
        userData.put("autoRedirect", true); // 标记需要自动跳转

        // 更新状态为已完成注册，前端检测到后会自动跳转到用户信息页面
        updateLoginStatus(loginId, openId, "subscribed_and_registered", userData);
        log.info("用户关注完成，准备跳转到用户信息页面: loginId={}, openId={}", loginId, openId);
      }

    } catch (Exception e) {
      log.error("处理带参数关注事件失败: openId={}, sceneStr={}", openId, sceneStr, e);
    }
  }

  /**
   * 处理新关注用户（使用XML中的用户信息）
   */
  private void handleNewSubscriberWithUserInfo(String openId, WechatUserInfo userInfoFromXML) {
    try {
      log.info("处理新关注用户（使用XML用户信息）: {}", openId);

      // 1. 优先使用XML中的信息，然后通过API补充
      WechatUserInfo completeUserInfo = getCompleteUserInfo(openId, userInfoFromXML);

      // 2. 执行用户注册流程
      com.example.service.UserService userService = getApplicationContext().getBean(
          com.example.service.UserService.class);
      String keyCloakUserId= userService.autoRegisterUser(openId);
      String loginId = com.example.controller.QRLoginController.getCurrentLoginId();
      if (loginId != null) {
        log.info("从ThreadLocal中获取到loginId: {}", loginId);

        // 创建包含用户信息的数据对象
        java.util.Map<String, Object> userData = new java.util.HashMap<>();
        userData.put("openId", openId);
        userData.put("keyCloakUserId", keyCloakUserId);
        userData.put("source", "new_subscriber_with_threadlocal");
        userData.put("timestamp", System.currentTimeMillis());
        userData.put("redirectTo", "/user/profile");

        QRLoginController.updateQRCodeStatus(loginId, "subscribed_and_registered", userData);

      }
    } catch (Exception e) {
      log.error("处理新关注用户自动注册失败: {}", openId, e);
    }
  }

  /**
   * 获取完整的用户信息（优先使用XML信息，然后通过API补充）
   */
  private WechatUserInfo getCompleteUserInfo(String openId, WechatUserInfo userInfoFromXML) {
    try {
      log.info("获取完整用户信息: openId={}", openId);

      // 1. 先尝试通过公众号API获取详细信息
      WechatUserInfo apiUserInfo = getUserInfoFromPublicAPI(openId);

      if (apiUserInfo != null && apiUserInfo.getNickname() != null && !"微信用户".equals(
          apiUserInfo.getNickname())) {
        // API获取成功，使用API信息
        log.info("通过API成功获取用户详细信息: nickname={}", apiUserInfo.getNickname());
        return apiUserInfo;
      } else {
        // API获取失败或信息不完整，使用XML信息 + 基本信息
        log.info("API获取失败，使用XML信息补充基本信息");

        WechatUserInfo completeInfo =
            userInfoFromXML != null ? userInfoFromXML : createBasicUserInfo(openId, true);

        // 如果XML中没有昵称，设置默认值
        if (completeInfo.getNickname() == null || completeInfo.getNickname().isEmpty()) {
          completeInfo.setNickname("微信用户");
        }

        // 确保基本字段不为空
        if (completeInfo.getLanguage() == null) {
          completeInfo.setLanguage("zh_CN");
        }
        if (completeInfo.getCountry() == null) {
          completeInfo.setCountry("中国");
        }

        completeInfo.setSubscribe(1); // 关注事件说明已关注

        log.info("使用组合信息: openId={}, nickname={}, hasAvatar={}", openId,
            completeInfo.getNickname(), completeInfo.getAvatarUrl() != null);

        return completeInfo;
      }

    } catch (Exception e) {
      log.error("获取完整用户信息失败，使用基本信息: openId={}", openId, e);
      return createBasicUserInfo(openId, true);
    }
  }

  /**
   * 设置Spring应用上下文
   */
  @Override
  public void setApplicationContext(
      org.springframework.context.ApplicationContext applicationContext) {
    this.applicationContext = applicationContext;
  }

  /**
   * 获取Spring应用上下文
   */
  private org.springframework.context.ApplicationContext getApplicationContext() {
    return this.applicationContext;
  }
}