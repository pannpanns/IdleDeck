package id.roaltsaku.launcher;

import android.graphics.Bitmap;
import android.util.Base64;

import java.util.HashMap;
import java.util.Map;

/**
 * Compact 12x12 visual RGB+alpha templates for official Anime Pixel Legends raid drop icons.
 * Used together with PressStart2P OCR + Boss + Border Rarity in AplRaidTracker for hybrid
 * image + text recognition.
 */
final class AplItemTemplates {
    static final int SIZE = 12;
    private static final Map<String, byte[]> TEMPLATES = new HashMap<>();

    static {
        put("arsenal_horror_heart", "AAAAADMwQyMzIQAAAABDMUMjIiAAAAAAAAAAACIgQydDKVM1QzVDOUIoERAAAAAAAAAAAFAAMiIzKFQ+VD5DKDIiAAAAAAAAAAAAACIiQzlUSWVfZE9USUM5IiIAAAAAAAAzM0M4Qz1lX2VfZV9lX0M9MzgiIwAAAAAyI0M8ZV91X4RPc091X2VPMzwiIgAAAABlVWVeZU91X3I/cj91X2RPZV1lVAAAAAAyMkM8VE91X2RPZE91X1Q/QzwzMQAAAAAiIzI6My1UT2VfZV9UTzMtMjkiIwAAAAAAACIiMjoyKWVPVE8yKTI6ISIAAAAAAAAAADMwEREzIVRJVEkyIRERMAAAAAAAAAAAAAAAAAAAAERBRDEAAAAAAAAAAAAA");
        put("arsenal_horrors_maw", "AAAzMBEQAAAAAAAAQiBVAAAAAAAAAAAAIiEzOURJQ0NmUodldmhmVEMxAAAAAAAAMzMyPkNPVE5mXph/qH6HanZVQzIAAAAAIiIyO0M/dm+Hf6mPh2+ofnZaMyMAAAAAAAAiITM6Qz9EP5h/mH+Hb1RNMzgiIgAAAABEQXZsdl92X5h/h29lT1Q/Qz4yOCIgAAAzMHZUdmtlT4ZfVE9UP2QvVE9mWmVRAAAAADMwIRNDLFQuVD92X1RPVE9UXlVDAAAAAAAAAABUF1QbVB4zLWVbZV0yNzMwAAAAAAAAAABTEmQbVBkiI0QzQzIwMAAAAAAAAAAAAAAAAFMRMgEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
        put("arsenal_horror_rifle", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAMzAyMAAAAAAAAAAAAAAAAAAAMzBlU1RDMzcyOyIiAAAAAAAAAAAAAFVQZld2bGVcMj0iLCEjAAAAAAAAd3BlQnZph3+Hf0RPIiwiKiIiAAAAADMwdmOHbIdvh29lTzIsMisiIgAAAAAAAEMzZV1lX2Vfdl9DP1M7IioiIwAAAAAyMkNLQ08zP0Q+VEwyL1Q+MiMAAAAAIiJESzM+IioiKDIlIiMyLVM/QzQAAAAAIiIyKiIlERAAAAAAERAiJDImMiEAAAAAAAAREAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
        put("bandage_wraps", "AAAAAAAAAAAxMEJCQ0IyMhAQAAAAAAAAAAAAACAgVFWFapZthW2FbXVpMjIAAAAAAAAAAFNFl35jX1I/QT9kX6iPVEcAAAAAAAAxIYZruZ+Gf3VvqI/Kr8qfhWwxMgAAAAAxM4Zuyp/cv9uvuZ+oj3VfdV5CNAAAAAAxMpd+yZ+Gf5d/uZ/Kn6d/U0ohIAAAAAAhImRdZF+Wf4ZvuZ+nf5d/hm0yMgAAAABlaLmfhn/Kr9uvuZ+Xf5d/uI9TSCAgEBBkWoZ8VFhla3Vvl3+4j8mf2p9kWhAgICAhNRAiVFWojbmedmuojrmehm1CRAAAAAAAACAgU0llaWRYITRlalRVICIAAAAAAAAAAAAAECEQEBAgEBAQEAAAAAAAAAAA");
        put("bladed_arm", "AAAAAAAAAAAAAAAAAAAAAAAAESAQEAAAAAAAAAAAAAAAAAAAAAAAAAAAVFZkVgAAAAAAAAAAAAAAAAAAAAAAACExmIqYjBARAAAAAAAAAAAAACAgUTWBSHVr3M+ojBARAAAAAAAAAAAgIDAkcT2hT6ePqJ+GeQAgAAAAAAAAMCFRN5JOoU+RT4NPUkxDQwAAAAAAABARYTqRT6E/gD9wP2AtMCQAAAAAAABDUmVpgk+RT4A/YC9gKyAiAAAAAAAAICCHeamfqJ+Xf2E+QCgwIgAAAAAAAAAAISFlW4Z+h36XjTE1ICAAAAAAAAAAAAAAADARIkNGU0dTRgAAAAAAAAAAAAAAAAAAAAAAAAAwEBAQEAAAAAAAAAAAAAAAAAAA");
        put("bone_scope_visor", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAERAzMTMgAAAAAAAAAAAAAAAAERAiJCIpIitUTXdrZVZCIAAAAAAAACEhIigiLiEtERplXZh/h29lViIgAABURERLIi8RGiIkh3iHb1RPQz9VTUMzMzGYi4d/dm+HfamNmH9DPzIuQ08yLCIiMiJ2XXZvh3+Yf2VfVE9CPzM/Qz8yLiETERMyPlI/Mj8zPzM/Mz8iLyIvMz8iLiETERAiKUI/Ii4iLCIuIiohLSEeMi0hJQAAAAARISEnERUREREoIikhKiIpERIAAAAAAAAAAAAAAAAAABEQEREREAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
        put("bullet_belt", "AAAAAAAAAAAAACEiIiMhIhEQAAAAAAAAAAAAAAAAIgAiJSIsIi4zPUM7QzYzMAAAAAAAABERQzgyLhEfER0yPkM/ZD5DNQAAAAAAADImQz8iLxEaERMyPUM/ZD9DOSIgAAARESIrIi8RGxERIiYzP1Q/VD9UOiEhAAAiJiIvER4REyIiMj0zP2Q/ZD9UOREQEREiKyEvERkhIzI7Mz9UP2VPZE8zJiIgISIiLTI/IisyPTM/VD9lP2RPQzszMgAAISEyPTM/Mz9DP1Q/ZT9kP0M8QzUAAAAAEREiLDM/Mi9UP2Q/ZT9TPUM2AAAAAAAAAAAiKDI+IiwyLVQ9QzkzJCIgAAAAAAAAAAARESEiISEhIjIiMRAAAAAAAAAAAAAA");
        put("cloud_lotus_throne", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEIAlyOWFFMQAAAAAAAAAAAAAAAAAABTEacopxumHJYYUwEAAAAAAAAAAAAAdUGWKKcsyR7IHpYbpyhjEAAAAABVUJdzyquobqYdhBeVCKYup0xkIgAAYzC6lsutuY+FT2M/Yj5jLpdfy6+5mGVQdmHLrbqPhT9jP2I/Yj9iP4ZPy6/KrnZjVECXeKdOlj+nP4UvhS+mL7hvuZ+YiWVRAABDMHQpqG7Ln7qPuY+WToZMhmVkQQAAAAAzAJYohUe6ncqvqIqGR4YoUAAAAAAAAAAAAHQRYxB1UoZkVFF1EYUTAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
        put("crimson_core", "AAAAAAAAAAAAACEBIQEAAAAAAAAAAAAAAAAAAAAAVCIiA2QWVBYyE1QiAAAAAAAAAAAAAFMShitkGJcthi1kGIcrUxIAAAAAAAAAAGQWdR5jHYQvhB9jHXUeZBUAAAAAAAAAAEITQhuCLsNPoB9xHkIbQgMAAAAAAAAAAHUlhS7DP+I/wC+RH4UdZBUAAAAAAAAgAGQach+RH7AfsB+BH2IfYxkwAAAAAAAAAEIDchqTH5AfkB+DH1IaQhIAAAAAAAAAADAAhhmDH6AfkB9zH3UYAAAAAAAAAAAAAAAAQgJSGYIfch9SGUICAAAAAAAAAAAAAAAAAAAxAGQYYxdBAAAAAAAAAAAAAAAAAAAAAAAAAEMRQxAAAAAAAAAAAAAA");
        put("crown_of_the_black_eclipse", "AAAAAAAAAAAAADAwISIRIQAAAAAAAAAAAAAAAAAAAAAyQEJHMToRIQAAAAAAAAAAAAAAADIxITNCR0JOMTUAMDIyMjEAAAAAAAAhMTJJIThCPUE/MkQhIEJKQkcRMQAAMTIhOjE+MjlkX0I/ITUyRkJOMTkyODJBMTQyPyEvZE9jT2RfMjwxPiEuMjhCTUJEITIxPjI/ZF+Xf3VvQk8xPzI+MT4xPCEiITExPDI/U092b1NPMT8xPzI/MT8xOiIgAAAxOjE/IT8yPyI/IT8yP0JPMT8hJgAAMzAhKCEvIS8iPyI/Ij8hPyEvITwRIQAAAFARISEnITwxPTE+MT0xPCEpESMAAAAAAAAAAAAAISAhMSEyITIhITAwAAAAAAAA");
        put("crystal_cloak", "AAAAAAAAAAAAAAAwISAAAAAAAAAAAAAAAAAAAAAAEBBCRFNGc0pCRTEyAAAAAAAAAAAAACAhZWl2bZZ/s1+GfnVrQkUAAAAAAAAAAFEzckyGb4Vvk1+Gb4RfUTcwEAAAAAAQEVE6g1+Fb3VvZF91b4NfYT0gIwAAAAAQIFNJhn9jX2E/c09RP4Z/ZF0xMwAAAAAQEEAocT+QP6A/YC+AP3A/UTsgIgAAAABQJKA9kD+hP3A/YD9wP7A/kD5QJgAAADBQKGAucD+AP4A/cD+AP3A/UC4wJQAAAAAQEXAqgD6QP0AuQC2AP4A9cD1QJQAAAAAAADAkQCVAKSAkICMwKEAkQCMwIwAAAAAAAAAAAAAQEQAAAAAQEAAAAAAAAAAA");
        put("flower_shawl", "AAAAAAAAMSFBMjAwICBBMjExAAAAAAAAAAAAAEEyg1txTWFKYUlxTYNcUUMAAAAAAAAxMWFKk19hT0A/QD9hT5NvYUkwIQAAEDBiSZNfgj+ST4Nfk1+CT4I/kl9iSAAAEBFBOoE/oS+RL5JPkk+RL6EvgS9BORAQMDGCW4JPgT9xL5Ivki9xL4E/gU9ySiAgMTJRTWI/gl+ST5EvkS+BT4JPYj9RTTEhICAwKVI/UT9yX4Jfgl9yT1E/Uj8wKBAQAAAgIYFMUD1QPmJPck9APVE8gTwgEgAAAAAAADAjIBJAKGE/UT0wJTARMCIAAAAAAAAAAAAAAAAgIGE3YCYAAAAAAAAAAAAAAAAAAAAAAAAAABAQICAAAAAAAAAAAAAA");
        put("frostbite_katana", "AAAAAAAAAAAAAAAAAAAAAAAAAAAjUTRQAAAAAAAAAAAAAAAAAAAAAAAAVVB4lmiDAAAAAAAAAAAAAAAAAAAAAAAAiaOauleRAAAAAAAAAAAAAAAAAAAAAHmRm8p5pgVQAAAAAAAAAAAAAAAAAACJoavKirg2cAAAAAAAAAAAAAAAAAAAeJKLynq4NnEAAAAAAAAAAABwRGJEUHmkestpt0eAAAAAAAAAAAAAAEVzWJt4qWm7R6UlcAAAAAAAAAAAAAAAACRlR45YrTWFAAAAAAAAAAAAAAAAAHACVAJaJGY1dDVwAAAAAAAAAAAAAAAAV4I1ehJTAFAAAAAAAAAAAAAAAAAAAAAARXA1cgBwAAAAAAAAAAAAAAAAAAAAAAAA");
        put("fused_devil_scythe", "AAAAAAAAAABwAAAAMzEyMSAgAAAAAAAAAAAAAAAAISAyMzNFV4ozSUE4ICUwIgAAAAAAABEQRWZonWivV59TX0E7QTlBSSAgAAA0UmiZaa53j4Vfkz+CP4E/UU5BOSAgAAAzR1mvdm+1L7YekxtyLZV/Y1wgIgAAAABXeHiPlS10GUIVMCJSS1NbMTkgIAAAEBBXi2VMUhIQECARQUpBSiAiEBEAAAAAEBAzWSIzAAAwMEFHQU0wNQAAAAAAAAAAAAAQIhARITMxNUFNcRiSEQAAAAAAAAAAAAAAADExUjxSPXEr0wfyAAAAAAAAAAAAAAAAACAgYilyG2ET8wEAAAAAAAAAAAAAAAAAAAAAMBEwEQAAAAAAcAAAAAAAAAAA");
        put("glacier_leash", "AAAAAAAAAAAAAGZhZnIzMAAAAAAAAAAAAAAAADZgeJV4mWebeb1niHiWVnEAAAAAAABmYGeFea5or1efV69or2iveKtmgwAAAABnhHmuZ641eSNkJHMkZkaKea9omVVQRFBomWieI2YAIAAAAAAAACNSZ554rUViI0NnnkaMI0EAAAAAM1BmcmeGV55XmSJAI0BGiGiueahEUWZyVXpEfUWOVo9mhzMwAAA0ckedea9om1aLRX4zWDNHNGtWfCIxAAAFUDRzNYlXnledNH5VflQ+VW5EahEQAAAAAAAAI2AjUiNBM1RWfFZ9M0VEUQAAAAAAAAAAAAAAAAAAMzB5qGmpM0AAAAAAAAAAAAAAAAAAAAAAAAAjUCNRAAAAAAAA");
        put("krampus_unit", "AAAAAAAAAAAiICIxIjAiMAAAAAAAAAAAAAAAAAAAMzAzRERLVVhDRyIgAAAAAAAAAAAAAGZgiISqrLq/y7+prHZhAAAAAAAAAABVUJiUqqypr7u/qa+qroiEZmAAAAAAAACYk7q9ur+qr5iPmI+HjYeJdmdVUAAAAACYlrq/mZ+pr4ZvdU92bod5VEZUMQAAAACZmLu/hm91X2RPZD9TPVQ2dUh1QgAAAACHhKmsdWx1b4VfZV91WmVEZDpkQwAAAABVUGZhM0JEXGVpVF1VVmVRZUNkQAAAAAAAAFVQZWZDSSEgQ0dVZ3dwAAAAAAAAAAAAACIgRFpVVAAAVVREWiIgAAAAAAAAAAAAAAAgESIRIAAAISARIgAwAAAAAAAA");
        put("mask_of_the_owl_empress", "AAAAAAAAQ0JDMQAAAABCQUNBAAAAAAAAAAAwMGVThntDQ2JDYTJTRId6ZEMAAAAAAABlVYd8l3pRNZNcgktBNKiLhmxkVAAAAAB1V7iPyZ6FbpNPg0+FbsqfqI9kVgAAMDBlWKd/p3+oj6Z/pn+oj6d/p35kVwAAAABCMoVcl391X4NPg0+Fb5d/dVxCMQAAAABQUGQmZEyGb6iPqH+GbmQ8ZCUAAAAAAAAAAHM2YidTSYZvhm9TSGM4YjUAAAAAAAAAAHE2cSVTQqiNp3xDMXE2cTUAAAAAAAAAAEAQMBAAAJd5hmgAADAQMBAAAAAAAAAAAAAAAAAAAFNEU0QAAAAAAAAAAAAAAAAAAAAAAAAAABAQICAAAAAAAAAAAAAA");
        put("ribcage_arm_cannon", "AAAAAAAAAAAAAAAAERAREiIiISAAAAAAAAAAAAAAAAAAABEQMzczPUM+VUhUMQAAAAAAAAAAAABDMGVXZV5UT1RPZV92WSIgAAAAAAAAUABURnZfZV9VT2VfVD9USxEQAAAAAAAAVUR3bYdvZU9DPzI/Mi8iKhEQAAAAAGVUh32Hf1RPQz9UP0NPIi8iLBARAAAyIWVcZV9UT2VPQz9VT0M/IS0hJQAAAAAyNkRPRE9UX0M/VU9EPjIqERIAAAAAISEyPDI/Q09DTzMvVE4yJREQAAAAAAAAEBEhKyEvIS8yP0MtIiQwAAAAAAAAAAAAAAAiJCIsIi4iKyIUAAAAAAAAAAAAAAAAAAAAABERERMREQAAAAAAAAAAAAAAAAAA");
        put("ribcage_plate", "AAAAAAAAERAyMjI0MjQiIQAAAAAAAAAAAABEQUM2MzozPSIvMj8yPDM5QzREIAAAQzGHamVPVE9ET0NPQz9UT1RPdl52VgAAMzFDPFQ/ZV93b4d/dm93b2VPQz9DOAAAIiAyKXZvdm92b5h/h292b3ZvVU8hFQAAERAiK2Vfd292X5h/h292b3ZvRE8hFgAAAABDOGVfh392b5h/h2+Hb4dvVE4yIwAAAABDIlRNd292b1VPVV+Hb3ZfQzkiIAAAAAAAADIpZU9DP0M/Mz9EP1RPERUAAAAAAAAREDI6Q09DPzM/Mz8zP0M/ISUAAAAAAAAAACIkIikiLDM+Mj4iKyInISIAAAAAAAAAAAAAAAARESIkIiMREAAAAAAAAAAA");
        put("shroud_of_the_supreme", "AAAAAAAAECAxQiFAITAxQhAQAAAAAAAAAAAAAAAwISUxPSAqIDoxPRElAAAAAAAAAAAAACAiITwyLyEfIR8yPzE7ISEAAAAAAAAAACE1IS5DL1MvVC9DLyEuITUAAAAAAAAAMCEoIS8iLzIvMi8iLyEvISgAAAAAAAAgMiE8IS8hLxAfEB8hLyEvITwgIgAAAAAQIiEtER8hLxAvEC8hLxEfIS0QIgAAAAAxNiEvIS8wTyAvID8wTyEvIS8hRQAAAAARJhEvID9AXyA/ID9BXyE/ES8QJgAAAAAhOCE/ME9BbyA+ID5RbzBPIT8hNwAAAAAQIiE5IDQxSBAjECMxSCAkITkRIQAAAAAAACAhAAAQEAAAAAAAIAAAICEAAAAA");
        put("staff_of_seven_jewels", "AAAAAAAAAAAzAIYyljJwAAAAAAAAAAAAAHAAAAAAdRB1I4Qslix1JHUQAAAAAAAAAAAAAAAAZDSGTZUuli+WLXUkAAAAAAAAAAAAAIYylzt1PpYvli+WLpc7ZSIAAAAAAAAAAHYhhimWPpYvli+HPlYpRREAAAAAAAAAAAAAY0JzWIUshCxGWDQyAAAAAAAAAAAAAAAAAABAIHQodCczMAAAAAAAAAAAAAAAAAAAAAAAAFQnZCUAAAAAAAAAAAAAAAAAAAAAAAAAAFQnVCUAAAAAAAAAAAAAAAAAAAAAAAAAAHQodCYAAAAAAAAAAAAAAAAAAAAAAAAAAIQnhCYAAAAAAAAAAAAAAAAAAAAAAAAAAFIRUxAAAAAAAAAAAAAA");
        put("tome_of_the_dead", "AAAAAFMhVBIRECAQQiGGM4czMzAAAAAAAABUQnZLlz1kOkFbUUyWPqc8ZBIAAAAAIEBkWIdvdD9RX2F/YX9RT3QudCMAAAAAMTFkXZiPUl9hf3GPgZ9hf1FeMTMAAAAAMTBkWph/Ym9yn5Kvor+Sn1FvQUUAAAAAAABlWJh/Y29hf4GPgp9xj1FvQkkiIAAAAABDNId/hm9SX2F/cY9Rb1JPhj5kIgAAAABUQ3Zuhl+nP2JPUW9RX4U/py91JAAAAAAyMYd9hl+FP2RPdW+Gb6hvdU1CEQAAAAAiIFNIZV+Fb3N/l3+Wb5dfhj1UEgAAAAAAADEiYzpRXGFsMTgxNkMXUxUiEAAAAAAAAAAAEBAgITAhMDAAAAAAAAAAAAAA");
    }

    private static void put(String id, String b64) {
        TEMPLATES.put(id, Base64.decode(b64, Base64.DEFAULT));
    }

    static boolean hasTemplate(String itemId) {
        return TEMPLATES.containsKey(itemId);
    }

    /**
     * Extracts a 12x12 RGB sample (length 12*12*3 = 432) from the interior of the dropped item box
     * using box-filter averaging per cell for clean anti-aliased comparison.
     */
    static float[] sampleBoxRgb12(Bitmap bmp, int x0, int y0, int x1, int y1) {
        int bw = x1 - x0 + 1;
        int bh = y1 - y0 + 1;
        if (bmp == null || bw < 8 || bh < 8) return null;
        float[] rgb = new float[SIZE * SIZE * 3];
        int idx = 0;
        for (int ty = 0; ty < SIZE; ty++) {
            float cy0 = y0 + (ty * (float) bh) / SIZE;
            float cy1 = y0 + ((ty + 1) * (float) bh) / SIZE;
            int sy0 = Math.max(y0, (int) Math.floor(cy0));
            int sy1 = Math.min(y1, Math.max(sy0, (int) Math.ceil(cy1) - 1));
            for (int tx = 0; tx < SIZE; tx++) {
                float cx0 = x0 + (tx * (float) bw) / SIZE;
                float cx1 = x0 + ((tx + 1) * (float) bw) / SIZE;
                int sx0 = Math.max(x0, (int) Math.floor(cx0));
                int sx1 = Math.min(x1, Math.max(sx0, (int) Math.ceil(cx1) - 1));
                int sr = 0, sg = 0, sb = 0, cnt = 0;
                for (int y = sy0; y <= sy1; y++) {
                    for (int x = sx0; x <= sx1; x++) {
                        int c = bmp.getPixel(x, y);
                        sr += (c >> 16) & 0xFF;
                        sg += (c >> 8) & 0xFF;
                        sb += c & 0xFF;
                        cnt++;
                    }
                }
                float inv = cnt > 0 ? (1f / cnt) : 1f;
                rgb[idx++] = sr * inv;
                rgb[idx++] = sg * inv;
                rgb[idx++] = sb * inv;
            }
        }
        return rgb;
    }

    /**
     * Computes brightness-invariant normalized RGB cross-correlation (75%) + foreground chromaticity
     * similarity (25%) between a live item-box crop and an official item template. Returns 0.0..1.0.
     * Invariant to darker in-game box gamma vs bright official web PNGs.
     */
    static float matchScore(float[] cropRgb, String itemId) {
        if (cropRgb == null) return 0f;
        byte[] packed = TEMPLATES.get(itemId);
        if (packed == null || packed.length < SIZE * SIZE * 2) return 0f;
        int n = SIZE * SIZE * 3;
        float[] tv = new float[n];
        float sumT = 0f, sumC = 0f;
        float chromaSum = 0f;
        int fgCnt = 0;
        for (int i = 0; i < SIZE * SIZE; i++) {
            int b0 = packed[i * 2] & 0xFF;
            int b1 = packed[i * 2 + 1] & 0xFF;
            int tr = ((b0 >> 4) & 0xF) * 17;
            int tg = (b0 & 0xF) * 17;
            int tb = ((b1 >> 4) & 0xF) * 17;
            int ta = (b1 & 0xF) * 17;
            int ci = i * 3;
            float cr = cropRgb[ci];
            float cg = cropRgb[ci + 1];
            float cb = cropRgb[ci + 2];
            float ftr, ftg, ftb;
            if (ta > 90) {
                ftr = tr; ftg = tg; ftb = tb;
                float ts = Math.max(1f, ftr + ftg + ftb);
                float cs = Math.max(1f, cr + cg + cb);
                chromaSum += Math.abs(ftr / ts - cr / cs)
                        + Math.abs(ftg / ts - cg / cs)
                        + Math.abs(ftb / ts - cb / cs);
                fgCnt++;
            } else {
                ftr = 22f; ftg = 14f; ftb = 26f;
            }
            tv[ci] = ftr; tv[ci + 1] = ftg; tv[ci + 2] = ftb;
            sumT += ftr + ftg + ftb;
            sumC += cr + cg + cb;
        }
        float meanT = sumT / n;
        float meanC = sumC / n;
        double num = 0.0, denT = 0.0, denC = 0.0;
        for (int i = 0; i < n; i++) {
            double dt = tv[i] - meanT;
            double dc = cropRgb[i] - meanC;
            num += dt * dc;
            denT += dt * dt;
            denC += dc * dc;
        }
        float ncc = (denT > 1e-4 && denC > 1e-4) ? (float) (num / Math.sqrt(denT * denC)) : 0f;
        float ncc01 = Math.max(0f, Math.min(1f, (ncc + 1f) * 0.5f));
        float chromaSim = fgCnt > 0 ? Math.max(0f, 1f - (chromaSum / fgCnt) * 1.5f) : 0f;
        return 0.75f * ncc01 + 0.25f * chromaSim;
    }
}
