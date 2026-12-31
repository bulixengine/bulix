package io.github.bulixengine.core.l2_document.css.property_values.color;

/** 色空間どうしの変換と色域の写像（行列は CSS Color 4 の color-conversion のもの）。{@link ColorParser} から分けた（BX-242）。 */
final class ColorSpaces {

    private ColorSpaces() {}

    private static final double[][] LIN_SRGB_TO_XYZ = {
            {0.41239079926595934, 0.357584339383878, 0.1804807884018343},
            {0.21263900587151027, 0.715168678767756, 0.07219231536073371},
            {0.01933081871559182, 0.11919477979462598, 0.9505321522496607}};
    private static final double[][] XYZ_TO_LIN_SRGB = {
            {3.2409699419045226, -1.537383177570094, -0.4986107602930034},
            {-0.9692436362808796, 1.8759675015077202, 0.04155505740717559},
            {0.05563007969699366, -0.20397695888897652, 1.0569715142428786}};
    private static final double[][] LIN_P3_TO_XYZ = {
            {0.4865709486482162, 0.26566769316909306, 0.1982172852343625},
            {0.2289745640697488, 0.6917385218365064, 0.079286914093745},
            {0.0, 0.04511338185890264, 1.043944368900976}};
    private static final double[][] XYZ_TO_LIN_P3 = {
            {2.493496911941425, -0.9313836179191239, -0.40271078445071684},
            {-0.8294889695615747, 1.7626640603183463, 0.023624685841943577},
            {0.03584583024378447, -0.07617238926804182, 0.9568845240076872}};
    private static final double[][] LIN_A98_TO_XYZ = {
            {0.5766690429101305, 0.1855582379065463, 0.1882286462349947},
            {0.29734497525053605, 0.6273635662554661, 0.0752914584939978},
            {0.02703136138641234, 0.07068885253582723, 0.9913375368376388}};
    private static final double[][] XYZ_TO_LIN_A98 = {
            {2.0415879038107465, -0.5650069742788596, -0.34473135077832956},
            {-0.9692436362808795, 1.8759675015077202, 0.04155505740717557},
            {0.013444280632031142, -0.11836239223101838, 1.0151749943912054}};
    private static final double[][] LIN_PROPHOTO_TO_XYZ_D50 = {
            {0.7977666449006423, 0.13518129740053308, 0.0313477341283922},
            {0.2880748288194013, 0.711835234241873, 0.00008993693872564},
            {0.0, 0.0, 0.8251046025104602}};
    private static final double[][] XYZ_D50_TO_LIN_PROPHOTO = {
            {1.3457989731028281, -0.25558010007997534, -0.05110628506753401},
            {-0.5446224939028347, 1.5082327413132781, 0.02053603239147973},
            {0.0, 0.0, 1.2119675456389454}};
    private static final double[][] LIN_REC2020_TO_XYZ = {
            {0.6369580483012914, 0.14461690358620832, 0.1688809751641721},
            {0.2627002120112671, 0.6779980715188708, 0.05930171646986196},
            {0.0, 0.028072693049087428, 1.060985057710791}};
    private static final double[][] XYZ_TO_LIN_REC2020 = {
            {1.7166511879712674, -0.35567078377639233, -0.25336628137365974},
            {-0.6666843518324892, 1.6164812366349395, 0.01576854581391113},
            {0.017639857445310783, -0.042770613257808524, 0.9421031212354738}};
    private static final double[][] D50_TO_D65 = {
            {0.955473421488075, -0.02309845494876471, 0.06325924320057072},
            {-0.0283697093338637, 1.0099953980813041, 0.021041441191917323},
            {0.012314014864481998, -0.020507649298898964, 1.330365926242124}};
    private static final double[][] D65_TO_D50 = {
            {1.0479297925449969, 0.022946870601609652, -0.05019226628920524},
            {0.02962780877005599, 0.9904344267538799, -0.017073799063418826},
            {-0.009243040646204504, 0.015055191490298152, 0.7518742814281371}};
    private static final double[][] XYZ_TO_LMS = {
            {0.8190224379967030, 0.3619062600528904, -0.1288737815209879},
            {0.0329836539323885, 0.9292868615863434, 0.0361446663506424},
            {0.0481771893596242, 0.2642395317527308, 0.6335478284694309}};
    private static final double[][] LMS_TO_XYZ = {
            {1.2268798758459243, -0.5578149944602171, 0.2813910456659647},
            {-0.0405757452148008, 1.1122868032803170, -0.0716766787716327},
            {-0.0763729366746601, -0.4214933324022432, 1.5869240198367816}};
    private static final double[][] LMS_TO_OKLAB = {
            {0.2104542683093140, 0.7936177747023054, -0.0040720430116193},
            {1.9779985324311684, -2.4285922420485799, 0.4505937096174110},
            {0.0259040424655478, 0.7827717124575296, -0.8086757549230774}};
    private static final double[][] OKLAB_TO_LMS = {
            {1.0, 0.3963377773761749, 0.2158037573099136},
            {1.0, -0.1055613458156586, -0.0638541728258133},
            {1.0, -0.0894841775298119, -1.2914855480194092}};

    /** D50 の白（CIE Lab の基準）。 */
    private static final double[] D50_WHITE = {0.3457 / 0.3585, 1.0, (1.0 - 0.3457 - 0.3585) / 0.3585};
    private static final double LAB_EPSILON = 216.0 / 24389.0;
    private static final double LAB_KAPPA = 24389.0 / 27.0;

    static double[] multiply(double[][] m, double[] v) {
        return new double[]{
                m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2],
                m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
                m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2]};
    }

    // ---- 伝達関数

    static double srgbToLinear(double v) {
        double a = Math.abs(v);
        return a <= 0.04045 ? v / 12.92 : Math.signum(v) * Math.pow((a + 0.055) / 1.055, 2.4);
    }

    static double linearToSrgb(double v) {
        double a = Math.abs(v);
        return a > 0.0031308 ? Math.signum(v) * (1.055 * Math.pow(a, 1 / 2.4) - 0.055) : 12.92 * v;
    }

    static double a98ToLinear(double v) {
        return Math.signum(v) * Math.pow(Math.abs(v), 563.0 / 256.0);
    }

    static double linearToA98(double v) {
        return Math.signum(v) * Math.pow(Math.abs(v), 256.0 / 563.0);
    }

    static double prophotoToLinear(double v) {
        double a = Math.abs(v);
        return a <= 16.0 / 512.0 ? v / 16.0 : Math.signum(v) * Math.pow(a, 1.8);
    }

    static double linearToProphoto(double v) {
        double a = Math.abs(v);
        return a >= 1.0 / 512.0 ? Math.signum(v) * Math.pow(a, 1.0 / 1.8) : 16.0 * v;
    }

    private static final double REC2020_ALPHA = 1.09929682680944;
    private static final double REC2020_BETA = 0.018053968510807;

    static double rec2020ToLinear(double v) {
        double a = Math.abs(v);
        return a < REC2020_BETA * 4.5 ? v / 4.5
                : Math.signum(v) * Math.pow((a + REC2020_ALPHA - 1) / REC2020_ALPHA, 1 / 0.45);
    }

    static double linearToRec2020(double v) {
        double a = Math.abs(v);
        return a >= REC2020_BETA ? Math.signum(v) * (REC2020_ALPHA * Math.pow(a, 0.45) - (REC2020_ALPHA - 1)) : 4.5 * v;
    }

    // ---- XYZ（D65）への往復

    /** 色を XYZ（D65）にする。欠けた成分は 0 として扱う。 */
    static double[] toXyzD65(ColorValue c) {
        double[] v = {ColorValue.zero(c.c0()), ColorValue.zero(c.c1()), ColorValue.zero(c.c2())};
        switch (c.space()) {
            case SRGB:
                return multiply(LIN_SRGB_TO_XYZ, new double[]{srgbToLinear(v[0]), srgbToLinear(v[1]), srgbToLinear(v[2])});
            case SRGB_LINEAR:
                return multiply(LIN_SRGB_TO_XYZ, v);
            case DISPLAY_P3:
                return multiply(LIN_P3_TO_XYZ, new double[]{srgbToLinear(v[0]), srgbToLinear(v[1]), srgbToLinear(v[2])});
            case DISPLAY_P3_LINEAR:
                return multiply(LIN_P3_TO_XYZ, v);
            case A98_RGB:
                return multiply(LIN_A98_TO_XYZ, new double[]{a98ToLinear(v[0]), a98ToLinear(v[1]), a98ToLinear(v[2])});
            case PROPHOTO_RGB:
                return multiply(D50_TO_D65, multiply(LIN_PROPHOTO_TO_XYZ_D50,
                        new double[]{prophotoToLinear(v[0]), prophotoToLinear(v[1]), prophotoToLinear(v[2])}));
            case REC2020:
                return multiply(LIN_REC2020_TO_XYZ, new double[]{rec2020ToLinear(v[0]), rec2020ToLinear(v[1]), rec2020ToLinear(v[2])});
            case XYZ_D65:
                return v;
            case XYZ_D50:
                return multiply(D50_TO_D65, v);
            case LAB:
                return multiply(D50_TO_D65, labToXyzD50(v));
            case LCH:
                return multiply(D50_TO_D65, labToXyzD50(lchToLab(v)));
            case OKLAB:
                return oklabToXyz(v);
            case OKLCH:
                return oklabToXyz(lchToLab(v));
            case HSL:
                return multiply(LIN_SRGB_TO_XYZ, linearFromSrgb(hslToSrgb(v)));
            case HWB:
                return multiply(LIN_SRGB_TO_XYZ, linearFromSrgb(hwbToSrgb(v)));
            default:
                throw new IllegalStateException(c.space().id);
        }
    }

    static double[] linearFromSrgb(double[] rgb) {
        return new double[]{srgbToLinear(rgb[0]), srgbToLinear(rgb[1]), srgbToLinear(rgb[2])};
    }

    /** XYZ（D65）を空間 {@code target} の成分にする。 */
    static double[] fromXyzD65(double[] xyz, ColorSpace target) {
        switch (target) {
            case SRGB: {
                double[] l = multiply(XYZ_TO_LIN_SRGB, xyz);
                return new double[]{linearToSrgb(l[0]), linearToSrgb(l[1]), linearToSrgb(l[2])};
            }
            case SRGB_LINEAR:
                return multiply(XYZ_TO_LIN_SRGB, xyz);
            case DISPLAY_P3: {
                double[] l = multiply(XYZ_TO_LIN_P3, xyz);
                return new double[]{linearToSrgb(l[0]), linearToSrgb(l[1]), linearToSrgb(l[2])};
            }
            case DISPLAY_P3_LINEAR:
                return multiply(XYZ_TO_LIN_P3, xyz);
            case A98_RGB: {
                double[] l = multiply(XYZ_TO_LIN_A98, xyz);
                return new double[]{linearToA98(l[0]), linearToA98(l[1]), linearToA98(l[2])};
            }
            case PROPHOTO_RGB: {
                double[] l = multiply(XYZ_D50_TO_LIN_PROPHOTO, multiply(D65_TO_D50, xyz));
                return new double[]{linearToProphoto(l[0]), linearToProphoto(l[1]), linearToProphoto(l[2])};
            }
            case REC2020: {
                double[] l = multiply(XYZ_TO_LIN_REC2020, xyz);
                return new double[]{linearToRec2020(l[0]), linearToRec2020(l[1]), linearToRec2020(l[2])};
            }
            case XYZ_D65:
                return xyz;
            case XYZ_D50:
                return multiply(D65_TO_D50, xyz);
            case LAB:
                return xyzD50ToLab(multiply(D65_TO_D50, xyz));
            case LCH:
                return labToLch(xyzD50ToLab(multiply(D65_TO_D50, xyz)), 0.0015);
            case OKLAB:
                return xyzToOklab(xyz);
            case OKLCH:
                return labToLch(xyzToOklab(xyz), 0.000004);
            case HSL:
                return srgbToHsl(fromXyzD65(xyz, ColorSpace.SRGB));
            case HWB:
                return srgbToHwb(fromXyzD65(xyz, ColorSpace.SRGB));
            default:
                throw new IllegalStateException(target.id);
        }
    }

    /** 成分を空間 {@code target} のものにする。sRGB の書き方の違い（hsl・hwb）どうしは XYZ を通さず、丸めの誤差を足さない。欠けた成分は 0。 */
    private static double[] converted(ColorValue c, ColorSpace target) {
        double[] v = {ColorValue.zero(c.c0()), ColorValue.zero(c.c1()), ColorValue.zero(c.c2())};
        double[] srgb = switch (c.space()) {
            case SRGB -> v;
            case HSL -> hslToSrgb(v);
            case HWB -> hwbToSrgb(v);
            default -> null;
        };
        if (srgb != null) {
            switch (target) {
                case SRGB: return srgb;
                case HSL: return srgbToHsl(srgb);
                case HWB: return srgbToHwb(srgb);
                default: break;
            }
        }
        return fromXyzD65(toXyzD65(c), target);
    }

    static ColorValue convert(ColorValue c, ColorSpace target) {
        if (c.space() == target) return c;
        double[] out = converted(c, target);
        return new ColorValue(target, out[0], out[1], out[2], c.alpha());
    }

    /**
     * 補間用の変換。同じ空間なら欠けた成分を保ち、そうでなければ欠けた成分を 0 として変換したうえで、
     * 極座標の色相が意味を持たない（彩度がほぼ 0 の）ときは欠けた色相にする（powerless）。
     */
    static ColorValue convertKeepingMissing(ColorValue c, ColorSpace target) {
        if (c.space() == target) return c;
        double[] out = converted(c, target);
        ColorValue converted = new ColorValue(target, out[0], out[1], out[2], c.alpha());
        return markPowerlessHue(converted);
    }

    static ColorValue markPowerlessHue(ColorValue c) {
        return switch (c.space()) {
            case HSL -> Math.abs(c.c1()) < 1e-6 ? new ColorValue(c.space(), Double.NaN, c.c1(), c.c2(), c.alpha()) : c;
            case HWB -> c.c1() + c.c2() >= 100 - 1e-6 ? new ColorValue(c.space(), Double.NaN, c.c1(), c.c2(), c.alpha()) : c;
            case LCH, OKLCH -> Double.isNaN(c.c2()) ? new ColorValue(c.space(), c.c0(), c.c1(), Double.NaN, c.alpha()) : c;
            default -> c;
        };
    }

    // ---- Lab / LCH / OKLab

    static double[] labToXyzD50(double[] lab) {
        double fy = (lab[0] + 16) / 116;
        double fx = lab[1] / 500 + fy;
        double fz = fy - lab[2] / 200;
        double x = fx * fx * fx > LAB_EPSILON ? fx * fx * fx : (116 * fx - 16) / LAB_KAPPA;
        double y = lab[0] > LAB_KAPPA * LAB_EPSILON ? Math.pow((lab[0] + 16) / 116, 3) : lab[0] / LAB_KAPPA;
        double z = fz * fz * fz > LAB_EPSILON ? fz * fz * fz : (116 * fz - 16) / LAB_KAPPA;
        return new double[]{x * D50_WHITE[0], y * D50_WHITE[1], z * D50_WHITE[2]};
    }

    static double[] xyzD50ToLab(double[] xyz) {
        double fx = labF(xyz[0] / D50_WHITE[0]);
        double fy = labF(xyz[1] / D50_WHITE[1]);
        double fz = labF(xyz[2] / D50_WHITE[2]);
        return new double[]{116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)};
    }

    static double labF(double t) {
        return t > LAB_EPSILON ? Math.cbrt(t) : (LAB_KAPPA * t + 16) / 116;
    }

    static double[] oklabToXyz(double[] lab) {
        double[] lms = multiply(OKLAB_TO_LMS, lab);
        return multiply(LMS_TO_XYZ, new double[]{lms[0] * lms[0] * lms[0], lms[1] * lms[1] * lms[1], lms[2] * lms[2] * lms[2]});
    }

    static double[] xyzToOklab(double[] xyz) {
        double[] lms = multiply(XYZ_TO_LMS, xyz);
        return multiply(LMS_TO_OKLAB, new double[]{Math.cbrt(lms[0]), Math.cbrt(lms[1]), Math.cbrt(lms[2])});
    }

    static double[] lchToLab(double[] lch) {
        double h = Math.toRadians(lch[2]);
        return new double[]{lch[0], lch[1] * Math.cos(h), lch[1] * Math.sin(h)};
    }

    /** 彩度が {@code achromatic} 未満なら色相は意味を持たないので NaN にする。 */
    static double[] labToLch(double[] lab, double achromatic) {
        double chroma = Math.hypot(lab[1], lab[2]);
        double hue = chroma < achromatic ? Double.NaN : ((Math.toDegrees(Math.atan2(lab[2], lab[1])) % 360) + 360) % 360;
        return new double[]{lab[0], chroma, hue};
    }

    // ---- HSL / HWB

    /** hsl（色相は度、s / l は 0〜100）を sRGB（0〜1）にする。 */
    static double[] hslToSrgb(double[] hsl) {
        double h = ((hsl[0] % 360) + 360) % 360;
        double s = hsl[1] / 100;
        double l = hsl[2] / 100;
        double a = s * Math.min(l, 1 - l);
        return new double[]{hslChannel(0, h, l, a), hslChannel(8, h, l, a), hslChannel(4, h, l, a)};
    }

    static double hslChannel(int n, double h, double l, double a) {
        double k = (n + h / 30) % 12;
        return l - a * Math.max(-1, Math.min(Math.min(k - 3, 9 - k), 1));
    }

    static double[] srgbToHsl(double[] rgb) {
        double max = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
        double min = Math.min(rgb[0], Math.min(rgb[1], rgb[2]));
        double l = (min + max) / 2;
        double d = max - min;
        double h = Double.NaN;
        double s = 0;
        if (d != 0) {
            s = l == 0 || l == 1 ? 0 : (max - l) / Math.min(l, 1 - l);
            if (max == rgb[0]) h = (rgb[1] - rgb[2]) / d + (rgb[1] < rgb[2] ? 6 : 0);
            else if (max == rgb[1]) h = (rgb[2] - rgb[0]) / d + 2;
            else h = (rgb[0] - rgb[1]) / d + 4;
            h *= 60;
        }
        if (s < 0) {
            h += 180;
            s = -s;
        }
        if (!Double.isNaN(h) && h >= 360) h -= 360;
        return new double[]{h, s * 100, l * 100};
    }

    static double[] hwbToSrgb(double[] hwb) {
        double w = hwb[1] / 100;
        double b = hwb[2] / 100;
        if (w + b >= 1) {
            double gray = w / (w + b);
            return new double[]{gray, gray, gray};
        }
        double[] rgb = hslToSrgb(new double[]{hwb[0], 100, 50});
        for (int i = 0; i < 3; i++) rgb[i] = rgb[i] * (1 - w - b) + w;
        return rgb;
    }

    static double[] srgbToHwb(double[] rgb) {
        double[] hsl = srgbToHsl(rgb);
        double w = Math.min(rgb[0], Math.min(rgb[1], rgb[2]));
        double b = 1 - Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
        return new double[]{hsl[0], w * 100, b * 100};
    }

    // ---- 色域の写像

    private static final double JND = 0.02;
    private static final double GAMUT_EPSILON = 0.0001;

    /**
     * 表示に使う sRGB（0〜1、ガンマ済み）。sRGB の範囲に収まる空間の値は切り詰め、
     * それ以外（lab / lch / oklab / oklch / 広色域 / XYZ）の範囲外は OKLCH の彩度を詰めて写す。
     */
    static double[] toDeviceSrgb(ColorValue c) {
        ColorValue clean = c.withoutMissing();
        if (clean.space().isSrgbBounded()) {
            return clip(converted(clean, ColorSpace.SRGB));
        }
        double[] linear = multiply(XYZ_TO_LIN_SRGB, toXyzD65(clean));
        if (inGamut(linear)) return clip(new double[]{linearToSrgb(linear[0]), linearToSrgb(linear[1]), linearToSrgb(linear[2])});
        return clip(gamutMap(toXyzD65(clean)));
    }

    static boolean inGamut(double[] linear) {
        double e = 0.000075;
        for (double v : linear) {
            if (v < -e || v > 1 + e) return false;
        }
        return true;
    }

    static double[] clip(double[] rgb) {
        return new double[]{Math.clamp(rgb[0], 0.0, 1.0), Math.clamp(rgb[1], 0.0, 1.0), Math.clamp(rgb[2], 0.0, 1.0)};
    }

    /** CSS ColorValue 4 §13.2 の写像。XYZ（D65）から sRGB（ガンマ済み）へ。 */
    static double[] gamutMap(double[] xyz) {
        double[] oklch = fromXyzD65(xyz, ColorSpace.OKLCH);
        double lightness = oklch[0];
        double chroma = ColorValue.zero(oklch[1]);
        double hue = ColorValue.zero(oklch[2]);
        if (lightness >= 1) return new double[]{1, 1, 1};
        if (lightness <= 0) return new double[]{0, 0, 0};

        double[] current = srgbOf(lightness, chroma, hue);
        if (inGamut(multiply(XYZ_TO_LIN_SRGB, toXyzD65(new ColorValue(ColorSpace.SRGB, current[0], current[1], current[2], 1)))) ) {
            return current;
        }
        double[] clipped = clip(current);
        if (deltaEOK(lightness, chroma, hue, clipped) < JND) return clipped;

        double min = 0;
        double max = chroma;
        boolean minInGamut = true;
        while (max - min > GAMUT_EPSILON) {
            double mid = (min + max) / 2;
            double[] candidate = srgbOf(lightness, mid, hue);
            boolean inside = isSrgbInGamut(candidate);
            if (minInGamut && inside) {
                min = mid;
                continue;
            }
            clipped = clip(candidate);
            double e = deltaEOK(lightness, mid, hue, clipped);
            if (e < JND) {
                if (JND - e < GAMUT_EPSILON) return clipped;
                minInGamut = false;
                min = mid;
            } else {
                max = mid;
            }
        }
        return clipped;
    }

    static double[] srgbOf(double l, double c, double h) {
        double[] xyz = oklabToXyz(lchToLab(new double[]{l, c, h}));
        return fromXyzD65(xyz, ColorSpace.SRGB);
    }

    static boolean isSrgbInGamut(double[] srgb) {
        double e = 0.0001;
        for (double v : srgb) {
            if (v < -e || v > 1 + e) return false;
        }
        return true;
    }

    static double deltaEOK(double l, double c, double h, double[] srgb) {
        double[] lab1 = lchToLab(new double[]{l, c, h});
        double[] lab2 = xyzToOklab(multiply(LIN_SRGB_TO_XYZ, linearFromSrgb(srgb)));
        return Math.sqrt(Math.pow(lab1[0] - lab2[0], 2) + Math.pow(lab1[1] - lab2[1], 2) + Math.pow(lab1[2] - lab2[2], 2));
    }
}
