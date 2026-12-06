package com.lab.cms.service;

import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 口令强度校验。
 *
 * <h3>为什么要校验"强度"而不只是"长度"</h3>
 * <p>{@code 12345678} 有 8 位，长度达标但一秒可破；
 * {@code password} 也在各类字典的第一页。只校验长度的策略等于没有策略。
 *
 * <h3>规则（README 与接口文档里同步写明，前端可提前校验）</h3>
 * <ol>
 *   <li>长度 8~32</li>
 *   <li>必须同时包含字母与数字</li>
 *   <li>不能是常见弱口令（内置 24 条字典，忽略大小写）</li>
 *   <li>不能包含用户名（长度 ≥3 时比对，忽略大小写）</li>
 *   <li>不能是"全同一字符"或"连续递增/递减"（abc123、123456、qwerty 这类）</li>
 * </ol>
 *
 * <h3>⚠️ 为什么登录不校验</h3>
 * <p>登录只比对密文。若登录也走上这套规则，任何历史弱口令账号都会立刻无法登录。
 * 强度校验只作用于<b>设置口令的时刻</b>：注册、自助改密、管理员重置。
 * 存量弱口令的治理应通过"下次登录强制改密"这类策略推进（本工程未做，README 已记为限制）。
 */
@Service
public class PasswordPolicyService {

    /** 内置弱口令字典（忽略大小写比较） */
    private static final Set<String> WEAK_DICTIONARY = new HashSet<>(Arrays.asList(
            "12345678", "123456789", "1234567890", "password", "passw0rd", "admin123",
            "admin888", "qwertyui", "qwerty123", "abc12345", "a1234567", "aa123456",
            "1qaz2wsx", "1q2w3e4r", "iloveyou", "welcome1", "p@ssw0rd", "root1234",
            "test1234", "monkey123", "letmein1", "sunshine", "princess", "football1"));

    /** 只允许可见 ASCII（避免中文/全角空格等口令带来的编码歧义） */
    private static final Pattern ALLOWED_CHARS = Pattern.compile("^[\\x21-\\x7E]+$");

    private static final Pattern HAS_LETTER = Pattern.compile(".*[A-Za-z].*");
    private static final Pattern HAS_DIGIT = Pattern.compile(".*[0-9].*");

    /**
     * 校验强度，不通过直接抛 13026，message 里给出具体原因（前端可直接弹）。
     *
     * @param rawPassword 明文口令（只在内存中比对，绝不写日志、绝不落库）
     * @param username    用户名（用于"口令不能包含用户名"这条规则，可传 null）
     */
    public void validate(String rawPassword, String username) {
        if (rawPassword == null || rawPassword.isEmpty()) {
            throw new BusinessException(ErrorCode.PASSWORD_WEAK, "口令不能为空");
        }
        String pwd = rawPassword;

        if (pwd.length() < SessionConstant.PASSWORD_MIN_LENGTH
                || pwd.length() > SessionConstant.PASSWORD_MAX_LENGTH) {
            throw new BusinessException(ErrorCode.PASSWORD_WEAK,
                    String.format("口令长度必须为 %d~%d 位",
                            SessionConstant.PASSWORD_MIN_LENGTH, SessionConstant.PASSWORD_MAX_LENGTH));
        }
        if (pwd.trim().length() != pwd.length() || pwd.contains(" ")) {
            throw new BusinessException(ErrorCode.PASSWORD_WEAK, "口令不能包含空格");
        }
        if (!ALLOWED_CHARS.matcher(pwd).matches()) {
            throw new BusinessException(ErrorCode.PASSWORD_WEAK, "口令只能使用字母、数字与常见英文符号");
        }
        if (!HAS_LETTER.matcher(pwd).matches() || !HAS_DIGIT.matcher(pwd).matches()) {
            throw new BusinessException(ErrorCode.PASSWORD_WEAK, "口令必须同时包含字母与数字");
        }
        if (WEAK_DICTIONARY.contains(pwd.toLowerCase())) {
            throw new BusinessException(ErrorCode.PASSWORD_WEAK, "该口令属于常见弱口令，请更换");
        }
        if (username != null && username.length() >= 3
                && pwd.toLowerCase().contains(username.toLowerCase())) {
            throw new BusinessException(ErrorCode.PASSWORD_WEAK, "口令不能包含用户名");
        }
        if (hasRepeatedCharRun(pwd)) {
            throw new BusinessException(ErrorCode.PASSWORD_WEAK, "口令不能包含 4 个以上重复的同一字符");
        }
        if (hasSequentialRun(pwd)) {
            throw new BusinessException(ErrorCode.PASSWORD_WEAK, "口令不能包含 4 位以上连续递增或递减的字符");
        }
        // 子串级弱口令：password1 / qwerty123! 这类"加个数字或符号就以为安全"的口令。
        // 只对长度 ≥6 的字典词做包含匹配，避免误伤（如 abc 这种短词会命中正常口令）。
        String lower = pwd.toLowerCase();
        for (String weak : WEAK_DICTIONARY) {
            if (weak.length() >= 6 && lower.contains(weak)) {
                throw new BusinessException(ErrorCode.PASSWORD_WEAK,
                        "口令包含常见弱口令片段（" + weak + "），请更换");
            }
        }
    }

    /**
     * 口令强度评分（0~4），前端可用来画进度条。仅作提示，不作拦截依据。
     */
    public int strength(String rawPassword) {
        if (rawPassword == null || rawPassword.isEmpty()) {
            return 0;
        }
        int score = 0;
        if (rawPassword.length() >= 8) {
            score++;
        }
        if (rawPassword.length() >= 12) {
            score++;
        }
        int kinds = 0;
        if (HAS_LETTER.matcher(rawPassword).matches()) {
            kinds++;
        }
        if (HAS_DIGIT.matcher(rawPassword).matches()) {
            kinds++;
        }
        if (rawPassword.matches(".*[^A-Za-z0-9].*")) {
            kinds++;
        }
        if (rawPassword.matches(".*[A-Z].*")) {
            kinds++;
        }
        score += Math.min(kinds, 4) / 2;
        return Math.min(score, 4);
    }

    /** 是否包含 4 个以上重复的同一字符（如 aaaaaaaa、1111） */
    private boolean hasRepeatedCharRun(String pwd) {
        int run = 1;
        for (int i = 1; i < pwd.length(); i++) {
            if (pwd.charAt(i) == pwd.charAt(i - 1)) {
                run++;
                if (run >= 4) {
                    return true;
                }
            } else {
                run = 1;
            }
        }
        return false;
    }

    /**
     * 是否包含 4 位以上"逐个 +1 或 -1"的连续串（12345678、abcdefg、98765432）。
     *
     * <p>⚠️ 这里必须判<b>连续片段</b>而不是整串：{@code abcdefg1} 这种
     * "连续段 + 收尾数字"的口令，若按整串判断会因为最后一位不连续而漏过。
     * 这个漏洞是单测抓出来的（PasswordPolicyServiceTest#连续递增被拒）。
     */
    private boolean hasSequentialRun(String pwd) {
        int ascRun = 1;
        int descRun = 1;
        for (int i = 1; i < pwd.length(); i++) {
            int diff = pwd.charAt(i) - pwd.charAt(i - 1);
            ascRun = (diff == 1) ? ascRun + 1 : 1;
            descRun = (diff == -1) ? descRun + 1 : 1;
            if (ascRun >= 4 || descRun >= 4) {
                return true;
            }
        }
        return false;
    }
}
