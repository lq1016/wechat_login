package com.example.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class UserStatusDto {
    private boolean loggedIn;
    private String openId;
    private String nickname;
    private boolean subscribed;
    private String keycloakUserId;
    
    public static UserStatusDto fromUser(com.example.entity.User user, String sessionOpenId) {
        if (user != null) {
            return new UserStatusDto(
                true,
                user.getOpenId(),
                user.getNickname(),
                user.getIsSubscribed() != null ? user.getIsSubscribed() : false,
                user.getKeycloakUserId()
            );
        } else {
            return new UserStatusDto(
                false,
                sessionOpenId,
                null,
                false,
                null
            );
        }
    }
}