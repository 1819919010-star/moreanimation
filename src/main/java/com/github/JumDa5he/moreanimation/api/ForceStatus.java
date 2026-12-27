package com.github.JumDa5he.moreanimation.api;

/**
 * 已确认的受力交互。region 对应 HitRegion 名称，pulling 为拉动方向，carrying 表示已承重。
 * 不暴露会话令牌、玩家身份或可变对象。
 */
public record ForceStatus(String region, boolean pulling, boolean carrying) {
}
