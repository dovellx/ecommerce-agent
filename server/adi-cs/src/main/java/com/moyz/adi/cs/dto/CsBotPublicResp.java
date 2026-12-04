package com.moyz.adi.cs.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 对买家侧公开的客服机器人基础展示信息（仅暴露 uuid、名称、欢迎语和推荐快捷问）。
 */
@Data
public class CsBotPublicResp {
    private String uuid;
    private String name;
    private String avatar;
    private String welcomeMessage;
    private List<String> quickQuestions = new ArrayList<>();
}
