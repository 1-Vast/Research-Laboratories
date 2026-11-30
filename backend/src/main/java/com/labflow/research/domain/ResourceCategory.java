package com.labflow.research.domain;

/** 实验室资源类别。与 V4 迁移里的 ck_lab_resources_category 保持一致。 */
public enum ResourceCategory {
    WORKSTATION,
    GPU,
    SERVER,
    EQUIPMENT
}
