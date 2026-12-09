package com.liugh.base;

public class PostpayDailyLimitException extends BusinessException {
    private static final long serialVersionUID = 1L;

    public PostpayDailyLimitException(long limit, long remaining, long requested) {
        super("平台当日限额 " + limit + " 条，剩余 " + remaining + " 条，本次提交 " + requested + " 条");
    }
}
