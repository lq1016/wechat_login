package com.example.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

@Data
public class WechatUserInfo {
    @JsonProperty("openid")
    private String openId;
    
    @JsonProperty("unionid")
    private String unionId;
    
    private String nickname;
    
    @JsonProperty("headimgurl")
    private String avatarUrl;
    
    private Integer sex;
    private String country;
    private String province;
    private String city;
    private String language;
    
    @JsonProperty("subscribe")
    private Integer subscribe; // 1已关注，0未关注
    
    @JsonProperty("subscribe_time")
    private Long subscribeTime;
}