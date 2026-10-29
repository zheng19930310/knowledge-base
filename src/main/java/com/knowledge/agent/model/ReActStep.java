package com.knowledge.agent.model;

import lombok.Data;

/**
 * ReAct 步骤解析结果 DTO
 */
@Data
public class ReActStep {
    private String thought;
    private String action;
    private String actionInput;
    private String finalAnswer;
}
