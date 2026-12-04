package com.example.kufim.common.util;

public final class PersonalDataMasker {
    private PersonalDataMasker() {}

    /**
     * 학번 마스킹. 앞 4자리만 남깁니다.
     *
     * <p>자릿수가 학교마다 달라 9자리라는 가정을 뺐습니다. 4자리 이하는 가릴 자리가 없어 전부 가립니다.
     */
    public static String studentNumber(String value) {
        if (value == null || value.length() <= 4) return "***";
        return value.substring(0, 4) + "*".repeat(value.length() - 4);
    }

    public static String phoneNumber(String value) {
        return value == null || value.length() != 11 ? "***"
                : value.substring(0, 3) + "****" + value.substring(7);
    }
}
