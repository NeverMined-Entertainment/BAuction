package org.by1337.bauction.util.common;

import org.by1337.bauction.Main;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NumberUtil {
    private static final Pattern BIDS_TIME_PATTERN = Pattern.compile("(\\d+)([дdhчмmсs])");

    public static String format(double value) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
        DecimalFormat df = new DecimalFormat("#.##", symbols);
        return df.format(value);
    }

    public static String formatNumberWithThousandsSeparator(double raw) {
        return formatNumberWithThousandsSeparator(format(raw));
    }

    public static String formatPrice(double raw) {
        String symbol = Main.getCfg() != null ? Main.getCfg().getCurrencySymbol() : "¤";
        return formatNumberWithThousandsSeparator(Math.round(raw)) + symbol;
    }

    public static String formatNumberWithThousandsSeparator(long raw) {
        return formatNumberWithThousandsSeparator(String.valueOf(raw));
    }

    public static String formatNumberWithThousandsSeparator(String raw) {
        StringBuilder formatted = new StringBuilder();
        String[] parts = raw.split("\\.");
        String integerPart = parts[0];
        String decimalPart = (parts.length > 1) ? "." + parts[1] : "";

        boolean negative = integerPart.startsWith("-");
        if (negative) {
            integerPart = integerPart.substring(1);
        }

        char[] integerDigits = integerPart.toCharArray();
        for (int i = integerDigits.length - 1, count = 0; i >= 0; i--, count++) {
            if (count > 0 && count % 3 == 0) {
                formatted.append(" ");
            }
            formatted.append(integerDigits[i]);
        }
        return (negative ? "-" : "") + formatted.reverse() + decimalPart;
    }

    public static double trim(double value) {
        return Double.parseDouble(format(value));
    }

    /**
     * Parses HolyWorld price strings: "1000", "1,500,000", "10k", "2.5k", "1kk", "1.5m".
     * Returns -1 if invalid or non-positive.
     */
    public static long parsePrice(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            return -1;
        }
        String input = rawInput.trim().toLowerCase(Locale.ROOT).replace(",", "").replace("_", "");
        long multiplier = 1L;
        if (input.endsWith("kk")) {
            multiplier = 1_000_000L;
            input = input.substring(0, input.length() - 2);
        } else if (input.endsWith("m") || input.endsWith("м")) {
            multiplier = 1_000_000L;
            input = input.substring(0, input.length() - 1);
        } else if (input.endsWith("k") || input.endsWith("к")) {
            multiplier = 1_000L;
            input = input.substring(0, input.length() - 1);
        }
        if (input.isEmpty()) {
            return -1;
        }
        try {
            double val = Double.parseDouble(input);
            if (!Double.isFinite(val) || val <= 0) {
                return -1;
            }
            double result = val * multiplier;
            if (result > Long.MAX_VALUE / 2.0) {
                return -1;
            }
            return Math.round(result);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Parses HolyWorld bid duration strings like "5m", "30м", "1h", "6ч", "1d", "1д", "1h30m", or raw seconds.
     * Returns -1 if invalid.
     */
    public static long parseTimeToSeconds(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            return -1;
        }
        String input = rawInput.trim().toLowerCase(Locale.ROOT);
        if (input.matches("\\d+")) {
            try {
                return Long.parseLong(input);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        Matcher matcher = BIDS_TIME_PATTERN.matcher(input);
        long total = 0;
        int matchedLen = 0;
        while (matcher.find()) {
            matchedLen += matcher.end() - matcher.start();
            long value;
            try {
                value = Long.parseLong(matcher.group(1));
            } catch (NumberFormatException e) {
                return -1;
            }
            switch (matcher.group(2)) {
                case "д", "d" -> total += value * 86400L;
                case "ч", "h" -> total += value * 3600L;
                case "м", "m" -> total += value * 60L;
                case "с", "s" -> total += value;
                default -> {
                    return -1;
                }
            }
        }
        if (matchedLen != input.length() || total <= 0) {
            return -1;
        }
        return total;
    }

    public static long getTime(String s) {
        StringBuilder number = new StringBuilder();
        StringBuilder type = new StringBuilder();
        long out = 0;
        char[] arr = s.toCharArray();

        for (char c : arr) {
            if (Character.isDigit(c)) {
                if (!type.isEmpty() && !number.isEmpty()) {
                    out += getResult(Integer.parseInt(number.toString()), type.toString());
                    number = new StringBuilder();
                    type = new StringBuilder();
                }
                number.append(c);
            } else {
                type.append(c);
            }
        }
        if (!type.isEmpty() && !number.isEmpty()) {
            out += getResult(Integer.parseInt(number.toString()), type.toString());
        }
        return out;
    }

    private static long getResult(int x, String s) {
        return switch (s) {
            case "s", "с" -> 1000L * x;
            case "m", "м" -> 60000L * x;
            case "h", "ч" -> 3600000L * x;
            case "d", "д" -> 86400000L * x;
            case "w" -> 604800000L * x;
            case "mo" -> 2629746000L * x;
            case "y" -> 31556908800L * x;
            default -> 0;
        };
    }

    public static boolean isDouble(String num) {
        Pattern pattern = Pattern.compile("(-?\\d+)([.])?(\\d+)?");
        Matcher matcher = pattern.matcher(num);
        if (matcher.find()) {
            return matcher.group().equals(num);
        } else
            return false;
    }
}
