package com.example.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class User {
    private Long id;
    private String openId;
    private String unionId;
    private String nickname;
    private String avatarUrl;
    private Integer sex; // 1男性，2女性，0未知
    private String country;
    private String province;
    private String city;
    private String language;
    private String keycloakUserId;
    private Boolean isSubscribed = false;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    
    public User() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }
}