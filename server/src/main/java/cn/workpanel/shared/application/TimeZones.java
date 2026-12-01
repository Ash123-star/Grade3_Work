package cn.workpanel.shared.application;

import java.time.ZoneId;

/** 业务统一时区常量。 */
public final class TimeZones {
    private TimeZones() { }

    public static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
}
