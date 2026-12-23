import com.xiaonongxingchen.emotodash.DashMath;

/** Desktop JVM checks for dashboard bindings (v2.1 wave particles).
 *  javac -encoding UTF-8 -d /tmp/tm app/src/main/java/com/xiaonongxingchen/emotodash/DashMath.java tests/DashMathTest.java
 *  java -cp /tmp/tm DashMathTest */
public class DashMathTest {
    static int checks;
    static void close(double a, double b, double eps, String what) {
        checks++;
        if (Math.abs(a - b) > eps) throw new AssertionError(what + ": " + a + " != " + b);
    }
    static void ok(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        // clamps / persisted indices
        ok(DashMath.clampStyle(9) == 2 && DashMath.clampStyle(-3) == 0, "style clamp");
        ok(DashMath.clampMode(5) == 1 && DashMath.clampMode(-1) == 0, "mode clamp");

        // spring converges, slight overshoot allowed, no NaN
        float[] st = {0f, 0f};
        for (int i = 0; i < 240; i++) DashMath.spring(st, 60f, 26f, 0.92f, 1f / 60f);
        close(st[0], 60, 0.5, "spring converges");
        float[] st2 = {0f, 0f};
        float peak = 0;
        for (int i = 0; i < 240; i++) {
            DashMath.spring(st2, 30f, 30f, 0.72f, 1f / 60f);
            peak = Math.max(peak, st2[0]);
        }
        ok(peak > 30f && peak < 38f, "lean spring gentle overshoot: " + peak);
        close(st2[0], 30, 0.5, "lean spring settles");

        // accel derivation: steady accel ~ +10 km/h/s, spikes clamped
        float acc = 0, prev = 0;
        for (int i = 1; i <= 60; i++) {
            float spd = i * (10f / 60f);
            acc = DashMath.accelStep(acc, prev, spd, 1f / 60f);
            prev = spd;
        }
        ok(acc > 7f && acc < 11f, "accel tracks +10: " + acc);
        float accBrake = DashMath.accelStep(0, 60, 20, 0.5f);
        ok(accBrake < -20f && accBrake >= -45f, "brake accel clamped: " + accBrake);
        close(DashMath.accelStep(3f, 10, 50, 0f), 3f, 0.001, "dt=0 keeps accel");
        close(DashMath.accelStep(3f, 10, 50, 9f), 3f, 0.001, "huge gap keeps accel");

        // particle intensity binding
        ok(DashMath.particleIntensity(0, 0) == 0f, "parked no particles");
        float cruise = DashMath.particleIntensity(60, 0);
        ok(cruise > 0.1f && cruise < 0.35f, "cruise gentle: " + cruise);
        ok(DashMath.particleIntensity(60, 18) > 0.9f, "hard accel explosive");
        ok(DashMath.particleIntensity(60, -15) < cruise, "braking calms particles");
        ok(DashMath.brakeIntensity(-20) > 0.9f, "hard brake red");
        ok(DashMath.brakeIntensity(0) == 0f, "no brake at cruise");
        ok("加速".equals(DashMath.driveModeLabel(40, 9)), "label accel");
        ok("制动".equals(DashMath.driveModeLabel(40, -9)), "label brake");
        ok("巡航".equals(DashMath.driveModeLabel(40, 0)), "label cruise");
        ok("驻车".equals(DashMath.driveModeLabel(0, 0)), "label parked");

        // v2.20 moon floats in space: lean TRANSLATES it sideways
        // (slight rise), pitch translates vertically, roll is a
        // whisper (<=7deg) — no tabletop rolling; invalid centred
        float[] m0 = DashMath.moonOffset(0, 0, true);
        close(m0[0], 0, 0.001, "moon centred upright");
        close(m0[1], 0, 0.001, "moon centred vertically");
        float[] mR = DashMath.moonOffset(45, 0, true);
        ok(mR[0] > 0.02f && mR[2] > 0f && mR[2] <= 7f,
                "moon translates right, tiny roll");
        ok(mR[1] < 0f && mR[1] > -0.012f, "lean gives slight rise");
        float[] mL = DashMath.moonOffset(-45, 0, true);
        ok(mL[0] < -0.02f && mL[2] < 0f && mL[2] >= -7f,
                "moon translates left, tiny roll");
        float[] mPitch = DashMath.moonOffset(0, 40, true);
        ok(mPitch[1] > 0.02f && Math.abs(mPitch[0]) < 0.001f,
                "pitch translates moon vertically");
        float[] mPitchUp = DashMath.moonOffset(0, -40, true);
        ok(mPitchUp[1] < -0.02f, "pitch up translates moon up");
        float[] mDemo = DashMath.moonOffset(34, 0, true);
        ok(mDemo[0] * 2048 > 50, "demo S-curve moon travel px: "
                + mDemo[0] * 2048);
        ok(mDemo[2] <= 7f, "demo moon roll stays tiny: " + mDemo[2]);
        ok(DashMath.starParallax(34, true) < -28, "star parallax amplified");
        // view geometry at 2048x930: r~330, ring 1.16r, moon 0.82r;
        // demo travel fits inside the ring, max lean clamps to the room
        float r2048 = DashMath.dashLayout(2048, 930, 0, 0, 0, 0, 0)[2];
        float room = r2048 * (1.16f - 0.82f);
        ok(mDemo[0] * 2048 <= room + 1, "demo moon travel inside ring room "
                + (mDemo[0] * 2048) + " <= " + room);
        float[] mMax = DashMath.moonOffset(60, 40, true);
        ok(mMax[0] * 2048 <= room + 1,
                "max lean translation fits ring room " + mMax[0] * 2048);
        ok(Math.hypot(mMax[0] * 2048, mMax[1] * 930) <= room + 30,
                "max lean+pitch near ring room (view clamps)");
        ok(r2048 > 300, "v2.3 dial radius bigger: " + r2048);
        float[] mFlat = DashMath.moonOffset(45, 0, false);
        close(mFlat[0], 0, 0.001, "flat phone moon centred");
        float[] mClamp = DashMath.moonOffset(131, 0, true);
        ok(mClamp[0] <= DashMath.MOON_MAX_DX_FRAC + 0.001f, "moon lean clamped");
        ok(DashMath.MOON_DIAMETER_FRAC >= 0.55f
                && DashMath.MOON_DIAMETER_FRAC <= 0.70f,
                "moon smaller than ring, speed ring outside it");
        ok(DashMath.MOON_RING_DIAMETER_FRAC > DashMath.MOON_DIAMETER_FRAC
                && DashMath.MOON_RING_DIAMETER_FRAC <= 1.0f, "effect ring bounds moon");
        ok(DashMath.starParallax(45, true) < 0, "stars parallax opposite");
        ok(DashMath.starParallax(45, false) == 0, "stars still when invalid");

        // glow bound to speed
        ok(DashMath.glowStrength(0, 120) < DashMath.glowStrength(60, 120), "glow rises");
        close(DashMath.glowStrength(200, 120), 1.0, 0.001, "glow capped");

        // demo profile sanity over the loop
        float maxSpd = 0, maxLean = 0, minAccel = 0, maxAccel = 0;
        for (double t = 0; t < 30; t += 0.1) {
            float[] d = DashMath.demoAt(t);
            ok(d[0] >= 0 && d[0] <= 75, "demo speed sane " + d[0]);
            ok(Math.abs(d[1]) <= 40, "demo lean sane " + d[1]);
            maxSpd = Math.max(maxSpd, d[0]);
            maxLean = Math.max(maxLean, Math.abs(d[1]));
            minAccel = Math.min(minAccel, d[3]);
            maxAccel = Math.max(maxAccel, d[3]);
        }
        ok(maxSpd > 60, "demo reaches cruise " + maxSpd);
        ok(maxLean > 25, "demo leans in curves " + maxLean);
        ok(maxAccel > 12, "demo hard launch " + maxAccel);
        ok(minAccel < -12, "demo hard brake " + minAccel);
        close(DashMath.demoAt(0)[0], 0, 0.01, "demo starts stopped");
        ok(DashMath.demoAt(29.9)[0] < 3, "demo ends near stop");
        float lightMin = 0, hardMin = 0;
        for (double t = 11; t < 13; t += 0.05)
            lightMin = Math.min(lightMin, DashMath.demoAt(t)[3]);
        for (double t = 17; t < 20; t += 0.05)
            hardMin = Math.min(hardMin, DashMath.demoAt(t)[3]);
        ok(lightMin < -5 && lightMin > -13, "demo light brake gentle: " + lightMin);
        ok(hardMin < -20, "demo hard brake strong: " + hardMin);
        ok(DashMath.demoAt(13)[0] > 48, "light brake keeps speed");
        ok(DashMath.demoAt(20)[0] < 22, "hard brake sheds speed");


        // ---- v2.1 particle layers ----
        ok(DashMath.clampParticleLevel(9) == 3 && DashMath.clampParticleLevel(-1) == 0,
                "particle level clamp");
        int[] parked = DashMath.particleLayerCounts(0f, 0f, 2, 1f);
        int[] cruiseCounts = DashMath.particleLayerCounts(0.25f, 0f, 2, 1f);
        int[] surge = DashMath.particleLayerCounts(1f, 0f, 2, 1f);
        int[] extreme = DashMath.particleLayerCounts(1f, 0f, 3, 1f);
        int[] low = DashMath.particleLayerCounts(1f, 0f, 0, 1f);
        int[] braking = DashMath.particleLayerCounts(0.2f, 1f, 2, 1f);
        ok(DashMath.particleTotal(cruiseCounts) > 350, "cruise still dense: "
                + DashMath.particleTotal(cruiseCounts));
        ok(DashMath.particleTotal(surge) > 1500, "surge at 高 >1500: "
                + DashMath.particleTotal(surge));
        ok(DashMath.particleTotal(extreme) > 2200, "极致 near pool: "
                + DashMath.particleTotal(extreme));
        ok(DashMath.particleTotal(extreme) <= DashMath.PARTICLE_POOL, "pool cap");
        ok(DashMath.particleTotal(low) < DashMath.particleTotal(surge), "低 < 高");
        ok(DashMath.particleTotal(braking) < DashMath.particleTotal(cruiseCounts),
                "braking contracts");
        ok(surge[2] > cruiseCounts[2] * 3, "foreground beams surge");
        int[] degraded = DashMath.particleLayerCounts(1f, 0f, 2, 0.3f);
        ok(DashMath.particleTotal(degraded) < DashMath.particleTotal(surge) * 0.5,
                "adaptive quality cuts count");
        ok(DashMath.particleTotal(parked) < DashMath.particleTotal(cruiseCounts),
                "parked sparse");

        // wave offset bounded + amplitude grows with intensity
        float maxCalm = 0, maxSurge = 0;
        for (float u = 0; u < 1f; u += 0.02f) {
            maxCalm = Math.max(maxCalm, Math.abs(DashMath.waveOffset(u, 0.3f, 1f, 0f, 1)));
            maxSurge = Math.max(maxSurge, Math.abs(DashMath.waveOffset(u, 0.3f, 1f, 1f, 1)));
        }
        ok(maxSurge > maxCalm * 1.8f, "wave amplitude surges");
        ok(maxSurge > 0.05f, "wave bands clearly undulate: " + maxSurge);
        ok(maxSurge < 0.11f, "wave offset bounded: " + maxSurge);
        ok(DashMath.particleFlow(60, 1f, 0f) > DashMath.particleFlow(60, 0.2f, 0f),
                "flow rises with intensity");
        ok(DashMath.particleFlow(60, 0.5f, 1f) < DashMath.particleFlow(60, 0.5f, 0f),
                "braking slows flow");

        // adaptive quality steps
        ok(DashMath.adaptiveQuality(1f, 30f) < 0.9f, "quality drops on long frames");
        ok(DashMath.adaptiveQuality(0.5f, 16f) > 0.5f, "quality recovers");
        ok(DashMath.adaptiveQuality(0.31f, 40f) >= 0.3f, "quality floor");

        // shockwave expands and fades
        float[] sw0 = DashMath.shockwave(0f), sw1 = DashMath.shockwave(1f);
        ok(sw1[0] > sw0[0] && sw1[1] == 0f && sw0[1] == 1f, "shockwave shape");

        // ---- tap gesture ----
        ok(DashMath.isTap(100, 100, 104, 102, 0, 120, 36), "short still tap");
        ok(!DashMath.isTap(100, 100, 220, 100, 0, 200, 36), "map drag not tap");
        ok(!DashMath.isTap(100, 100, 101, 101, 0, 900, 36), "long press not tap");
        ok(!DashMath.isTap(100, 100, 100, 100, 500, 400, 36), "time travel not tap");

        // ---- responsive layout across landscape sizes + cutout ----
        int[][] sizes = {{2400,1080},{2340,1080},{2048,930},{1920,1080},
                {1600,720},{1280,720}};
        for (int[] wh : sizes) {
            for (float menu : new float[]{0f, 1f}) {
                float[] lay = DashMath.dashLayout(wh[0], wh[1], 0, 0, 0, 0, menu);
                float cx = lay[0], cy = lay[1], r = lay[2], sc = lay[3];
                ok(cx - r * 1.3f > lay[4], "arc clears left params " + wh[0]);
                ok(cx + r * 1.3f < lay[5], "arc clears right params " + wh[0]);
                ok(cy - r * 1.22f > 0, "arc top inside " + wh[0]);
                ok(lay[6] + 30f * sc < wh[1] + 1, "bottom bar inside " + wh[0]);
                if (menu == 1f) {
                    // odometer pill (bottomY+13s) must clear the dock
                    // top (~86s from bottom) when the menu is open
                    ok(lay[6] + 13f * sc < wh[1] - 84f * sc,
                            "bottom bar clears dock " + wh[0] + "x" + wh[1]);
                    float[] closed = DashMath.dashLayout(wh[0], wh[1], 0, 0, 0, 0, 0);
                    ok(cy < closed[1], "instrument shifts up for dock");
                    ok(r > closed[2] * 0.68f, "arc shrink for dock bounded");
                }
                ok(DashMath.sideBlockWidth(cx, r, lay[4], true) > 90f * sc,
                        "side block usable " + wh[0] + "x" + wh[1]);
            }
            // cutout on the left
            float[] lay = DashMath.dashLayout(wh[0], wh[1], 90, 0, 0, 0, 0);
            ok(lay[4] > 90, "safe inset respected " + wh[0]);
            ok(lay[0] > wh[0] / 2f, "centre shifts with inset " + wh[0]);
        }

        // ---- v2.2 forward tunnel projection ----
        float[] t0 = DashMath.tunnelProjection(0f);
        float[] tMid = DashMath.tunnelProjection(0.5f);
        float[] t1 = DashMath.tunnelProjection(1f);
        close(t0[0], 0, 0.001, "tunnel starts at vanishing point");
        close(t1[0], 1, 0.001, "tunnel ends at viewer edge");
        ok(tMid[0] > 0.2f && tMid[0] < 0.45f, "tunnel radius super-linear: " + tMid[0]);
        ok(t1[1] > tMid[1] * 1.8f, "particles grow toward viewer");
        ok(t1[2] > t0[2], "particles brighten toward viewer");
        float prevR = -1;
        for (float d = 0; d <= 1.001f; d += 0.05f) {
            float rr = DashMath.tunnelProjection(d)[0];
            ok(rr >= prevR, "tunnel radius monotonic");
            prevR = rr;
        }
        ok(DashMath.tunnelTrailDepth(0.9f, 1f, 1.5f)
                < DashMath.tunnelTrailDepth(0.9f, 0f, 1.5f),
                "trails lengthen with intensity");
        ok(DashMath.tunnelTrailDepth(0.9f, 1f, 1.5f)
                < DashMath.tunnelTrailDepth(0.3f, 1f, 1.5f) + 0.6f,
                "trail tail behind head");
        close(DashMath.tunnelProjection(Float.NaN)[0], 0, 0.001, "tunnel NaN safe");

        // ---- v2.2 layout defensive fallback (dial never disappears) ----
        float[][] bad = {
                {Float.NaN, Float.NaN, 0, 0, 0, 0, Float.NaN},
                {2048, 930, -500, 99999, Float.NaN, -1, 99},
                {0, 0, 0, 0, 0, 0, 1},
                {1280, 720, 200, 200, 100, 100, 0.5f}};
        for (float[] b : bad) {
            float[] lay = DashMath.dashLayout(b[0], b[1], b[2], b[3], b[4], b[5], b[6]);
            ok(lay[2] >= 60f && lay[3] > 0.2f, "layout scale/radius positive");
            ok(!Float.isNaN(lay[0]) && !Float.isNaN(lay[1])
                    && !Float.isNaN(lay[6]), "layout finite");
        }
        // exact user size, dock open/closed: instrument fully on screen
        for (float menu : new float[]{0f, 0.5f, 1f}) {
            float[] lay = DashMath.dashLayout(2048, 930, 90, 0, 60, 0, menu);
            ok(lay[0] - lay[2] > 90 && lay[0] + lay[2] < 2048, "arc on screen 2048x930");
            ok(lay[1] - lay[2] > 0 && lay[1] + lay[2] < 930, "arc vertical on screen");
            ok(lay[4] > 90 && lay[5] < 2048 && lay[4] < lay[5], "side params on screen");
        }

        // ---- v2.2 map bottom chrome: no overlap, dock not truncated ----
        for (float[] cfg : new float[][]{
                {2048, 930, 923, 90, 0, 0, 2.625f},
                {2048, 930, 923, 0, 0, 0, 2.625f},
                {2400, 1080, 1080, 100, 0, 20, 3f},
                {1600, 720, 720, 60, 0, 0, 2f},
                {1280, 720, 580, 0, 0, 0, 1.8f}}) {
            float[] c = DashMath.mapBottomChrome(cfg[0], cfg[1], cfg[2],
                    cfg[3], cfg[4], cfg[5], cfg[6]);
            ok(c[0] >= cfg[3], "dock inside safe left");
            ok(c[2] <= cfg[0] - cfg[4], "dock inside safe right");
            ok(c[2] - c[0] > 500, "dock wide enough for all buttons: " + (c[2]-c[0]));
            ok(c[3] <= cfg[1] - cfg[5], "dock above safe bottom");
            ok(c[7] <= c[1] - 1, "follow above dock");
            ok(c[10] <= c[1] - 1, "loading above dock");
            ok(c[13] <= c[9] - 1, "attribution above loading");
            ok(c[4] >= c[0] && c[5] >= c[5], "follow inside map area");
            ok(c[8] > c[6], "loading centre clear of follow button");
        }

        // ---- v2.3 big dynamic number ----
        for (int style = 0; style < 3; style++) {
            ok(DashMath.numberSizeFactor(style) >= 0.92f,
                    "number factor big style " + style);
            float r = 330f;
            float two = DashMath.fittedNumberSize(r, style, 2);
            float three = DashMath.fittedNumberSize(r, style, 3);
            ok(two >= 0.92f * r, "two-digit number huge style " + style);
            ok(three * 3 * 0.62f <= 1.58f * r + 0.01f,
                    "three digits fit width style " + style);
            ok(three > 0.76f * r, "three digits still bigger than v2.2");
        }
        float prevScale = 0;
        for (float v = 0; v <= 160; v += 5) {
            float sc = DashMath.speedNumberScale(v);
            ok(sc >= prevScale, "speed number scale monotonic at " + v);
            ok(sc <= 1.20f + 0.001f, "speed number scale capped");
            prevScale = sc;
        }
        close(DashMath.speedNumberScale(0), 1.0, 0.001, "parked scale 1");
        ok(DashMath.speedNumberScale(90) > 1.18f, "fast number +20%");
        ok(DashMath.speedSkew(90) < DashMath.speedSkew(0) - 0.15f,
                "skew grows with speed");
        ok(DashMath.speedSkew(200) >= -0.33f, "skew capped");
        close(DashMath.speedJitterAmp(0, 0, 2.5f), 0, 0.001, "parked no jitter");
        ok(DashMath.speedJitterAmp(66, 14, 2.5f) > 3f, "demo jitter visible");
        ok(DashMath.speedJitterAmp(160, 45, 2.5f) <= 7.5f + 0.001f,
                "jitter capped at 3dp");
        ok(DashMath.speedJitterAmp(90, 10, 2.5f)
                > DashMath.speedJitterAmp(30, 10, 2.5f), "jitter grows with speed");
        // number + arc inside screen at all sizes, menu open/closed
        for (int[] wh : sizes) {
            for (float menu : new float[]{0f, 1f}) {
                float[] lay = DashMath.dashLayout(wh[0], wh[1], 0, 0, 0, 0, menu);
                float numSize = DashMath.fittedNumberSize(lay[2], 1, 3)
                        * DashMath.speedNumberScale(120);
                ok(numSize * 3 * 0.62f <= 1.90f * lay[2],
                        "fast three-digit number bounded " + wh[0]);
                ok(lay[1] - lay[2] * 1.16f > -20f * lay[3],
                        "moon ring near top inside " + wh[0]);
                ok(lay[0] - lay[2] * 1.16f > 0 && lay[0] + lay[2] * 1.16f < wh[0],
                        "moon ring horizontal inside " + wh[0]);
            }
        }

        // ---- v2.4 afterglow envelope ----
        ok(DashMath.effectTarget(0, 0) > 0.03f
                && DashMath.effectTarget(0, 0) < 0.10f,
                "parked idle drift floor");
        ok(DashMath.effectTarget(66, 14) > 0.85f, "surge target high");
        ok(DashMath.envelopeDecayTau(-3) > 1.4f, "light brake slow decay (v2.18 clock)");
        ok(DashMath.envelopeDecayTau(-20) < 0.6f, "hard brake fast decay");
        ok(DashMath.envelopeDecayTau(-6) > DashMath.envelopeDecayTau(-14),
                "decay tau monotonic in decel");
        // simulate: surge to ~1, then 1s light brake vs 1s hard brake
        float envLight = 0.95f, envHard = 0.95f;
        for (int i = 0; i < 60; i++) {
            envLight = DashMath.envelopeStep(envLight,
                    DashMath.effectTarget(58, -4), -4, 1f / 60f);
            envHard = DashMath.envelopeStep(envHard,
                    DashMath.effectTarget(30, -22), -22, 1f / 60f);
        }
        ok(envLight > 0.55f, "light brake keeps afterglow: " + envLight);
        ok(envHard < envLight - 0.25f, "hard brake decays much more: " + envHard);
        ok(envHard > 0.05f, "hard brake not cut to zero in 1s: " + envHard);
        // re-accelerate after light brake: back near peak quickly
        for (int i = 0; i < 30; i++)
            envLight = DashMath.envelopeStep(envLight,
                    DashMath.effectTarget(62, 14), 14, 1f / 60f);
        ok(envLight > 0.85f, "re-accel surges back: " + envLight);
        // brake tint lingers after light brake, fades after hard stop
        float tint = 0.6f;
        for (int i = 0; i < 60; i++)
            tint = DashMath.brakeEnvelopeStep(tint, 0, 1f / 60f);
        ok(tint > 0.05f && tint < 0.6f, "brake tint lingers then fades: " + tint);

        // ---- v2.4 space parallax: background gains below moon ----
        for (int layer = 0; layer < 3; layer++) {
            ok(DashMath.spaceParallaxGain(layer) < 0.5f,
                    "bg gain below moon layer " + layer);
            float[] off = DashMath.spaceOffset(45, 0, true, layer);
            float[] moon = DashMath.moonOffset(45, 0, true);
            ok(off[0] * moon[0] < 0, "bg moves opposite moon layer " + layer);
            ok(Math.abs(off[0]) < Math.abs(moon[0]) * 0.5f,
                    "bg travel smaller layer " + layer);
        }
        ok(Math.abs(DashMath.spaceOffset(45, 0, true, 2)[0])
                > Math.abs(DashMath.spaceOffset(45, 0, true, 0)[0]),
                "near layer parallaxes more than far");
        close(DashMath.spaceOffset(45, 0, false, 2)[0], 0, 0.001,
                "bg centred when lean invalid");

        // ---- v2.4 tunnel rings ----
        float[] rpPark = DashMath.tunnelRingParams(0, 0, 0.05f);
        float[] rpFast = DashMath.tunnelRingParams(72, 14, 0.95f);
        float[] rpCruise = DashMath.tunnelRingParams(50, 0, 0.3f);
        ok(rpPark[0] < 0.25f && rpPark[1] < 0.55f, "parked rings breathe slow/faint");
        ok(rpFast[0] > rpCruise[0] && rpCruise[0] > rpPark[0],
                "ring rate rises with speed/accel");
        ok(rpFast[1] > 0.9f, "fast rings bright");
        float[] sh0 = DashMath.tunnelRingShape(0f);
        float[] shMid = DashMath.tunnelRingShape(0.45f);
        float[] sh1 = DashMath.tunnelRingShape(1f);
        ok(sh1[0] > shMid[0] && shMid[0] > sh0[0], "rings expand outward");
        ok(shMid[1] > sh1[1] && shMid[1] > sh0[1], "rings clear then fade");
        ok(sh0[0] < 0.6f, "rings born near number");

        // ---- v2.4 average-speed sanity (726 km/h bug) ----
        close(DashMath.avgSpeedKmh(1010, 5000, 0) <= 160 ? 1 : 0, 1, 0.001,
                "avg capped at 160");
        ok(DashMath.avgSpeedKmh(1010, 5000, 0) < 200, "no 726 average");
        close(DashMath.avgSpeedKmh(10000, 600000, 80), 60, 0.5,
                "normal average exact");
        ok(DashMath.avgSpeedKmh(10000, 600000, 55) <= 55,
                "avg not above max by much");
        close(DashMath.avgSpeedKmh(500, 500, 60), 0, 0.001,
                "too little moving time -> 0");
        ok(DashMath.tripStatsImplausible(1010, 5000, 0),
                "dirty restart stats detected");
        ok(DashMath.tripStatsImplausible(1010, 0, 0),
                "distance without clock detected");
        ok(!DashMath.tripStatsImplausible(10000, 600000, 80),
                "healthy stats kept");
        ok(!DashMath.tripStatsImplausible(0, 0, 0), "fresh stats kept");
        ok(DashMath.tripStatsImplausible(10000, 600000, 40),
                "avg above max detected");

        // ---- v2.5 data reconciliation (avg 4 > max 2 screenshot) ----
        ok(DashMath.avgSpeedKmh(1240, 1116000, 2) <= 2,
                "avg never above max");
        close(DashMath.avgSpeedKmh(10000, 600000, 55), 55, 0.001,
                "avg hard-clamped to max");
        double[] rec = DashMath.reconcileDistances(1240, 1200);
        ok(rec[0] == 1240 && rec[1] == 1240, "odo raised to trip");
        rec = DashMath.reconcileDistances(500, 9000);
        ok(rec[0] == 500 && rec[1] == 9000, "healthy distances kept");
        ok(DashMath.displayTripM(1240, 1200) <= 1240
                && DashMath.displayTripM(1240, 1200) == 1240,
                "display trip reconciled");
        ok(DashMath.reconcileDistances(-5, Double.NaN)[1] == 0,
                "garbage distances sanitized");

        // ---- v2.5 map demo track ----
        double[] dt0 = DashMath.demoTrackAt(0, 38.0428, 114.5149);
        close(dt0[0], 38.0428, 1e-9, "demo track starts at base lat");
        close(dt0[1], 114.5149, 1e-9, "demo track starts at base lon");
        double[] dt15 = DashMath.demoTrackAt(15, 38.0428, 114.5149);
        double moved = Math.hypot((dt15[0] - 38.0428) * 111320,
                (dt15[1] - 114.5149) * 111320 * Math.cos(Math.toRadians(38)));
        ok(moved > 150 && moved < 600, "demo marker travels: " + moved);
        double[] dt30 = DashMath.demoTrackAt(30, 38.0428, 114.5149);
        close(dt30[0], 38.0428, 1e-6, "demo track loops at 30s");

        // ---- v2.7 arc-module fill (speed-bound, accel surge) ----
        close(DashMath.arcFillTarget(0, 120, 0), 0.04, 0.001,
                "arc fill parked floor");
        ok(DashMath.arcFillTarget(30, 120, 0)
                < DashMath.arcFillTarget(60, 120, 0)
                && DashMath.arcFillTarget(60, 120, 0)
                < DashMath.arcFillTarget(90, 120, 0),
                "arc fill rises with speed");
        ok(DashMath.arcFillTarget(120, 120, 0) > 0.9f,
                "arc fill near full at gauge max");
        ok(DashMath.arcFillTarget(40, 120, 16)
                > DashMath.arcFillTarget(40, 120, 0) + 0.15f,
                "acceleration surges arc fill upward");
        ok(DashMath.arcFillTarget(40, 120, -20)
                >= DashMath.arcFillTarget(40, 120, 0) - 0.001f,
                "braking does not cut arc target (decay handles it)");
        ok(DashMath.arcFillTarget(200, 120, 40) <= 1f
                && DashMath.arcFillTarget(Float.NaN, 0, Float.NaN) >= 0f,
                "arc fill clamped + garbage-safe");
        // step: fast attack, braking-governed decay, no overshoot
        float up = DashMath.arcFillStep(0.1f, 0.9f, 16f, 0.5f);
        ok(up > 0.75f && up <= 0.9f, "arc fill attack is fast: " + up);
        float lightBrake = DashMath.arcFillStep(0.8f, 0.3f, -3f, 0.5f);
        float hardBrake = DashMath.arcFillStep(0.8f, 0.3f, -20f, 0.5f);
        ok(lightBrake > hardBrake && hardBrake >= 0.3f,
                "light brake settles slower than hard brake");
        float f = 0.04f;
        for (int i = 0; i < 600; i++)
            f = DashMath.arcFillStep(f,
                    DashMath.arcFillTarget(66, 120, 0), 0f, 1f / 60f);
        close(f, DashMath.arcFillTarget(66, 120, 0), 0.01,
                "arc fill converges to cruise target");
        // bulge geometry: zero at ends, max in the middle
        close(DashMath.arcBulge(0f, 26f), 0, 0.001, "bulge zero at top");
        close(DashMath.arcBulge(1f, 26f), 0, 0.001, "bulge zero at bottom");
        close(DashMath.arcBulge(0.5f, 26f), 26, 0.001, "bulge max mid-arc");
        ok(DashMath.arcBulge(0.25f, 26f) > 0
                && DashMath.arcBulge(0.25f, 26f) < 26f,
                "bulge partial at quarter");

        // ---- v2.9: vertical arc ")" opening inward, gauges restored ----
        // right vertical arc: line outside capsules, ends at anchor,
        // middle bulging right toward the edge (middle x > end x),
        // opening faces screen centre — rider's hand-drawn arc
        close(DashMath.verticalArcLineX(0f, 1000f, 26f), 1000, 0.001,
                "vertical arc top end at anchor");
        close(DashMath.verticalArcLineX(1f, 1000f, 26f), 1000, 0.001,
                "vertical arc bottom end at anchor");
        close(DashMath.verticalArcLineX(0.5f, 1000f, 26f), 1026, 0.001,
                "vertical arc middle bulges toward edge (opening inward)");
        ok(DashMath.verticalArcLineX(0.5f, 1000f, 26f)
                > DashMath.verticalArcLineX(0f, 1000f, 26f)
                && DashMath.verticalArcLineX(0.5f, 1000f, 26f)
                > DashMath.verticalArcLineX(1f, 1000f, 26f),
                "vertical arc middle x greater than both ends");
        // capsules inside the line, middle rows further right, and
        // with the layout anchor 38 inside the margin nothing crosses
        // the margin: line middle = margin-12, capsule = margin-24
        float margin = 1000f, anchor = margin - 38f;
        float prevRight = -Float.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            float t = (i + 0.5f) / 8f;
            float cr = DashMath.arcCapsuleRight(t, anchor, 12f, 26f);
            ok(cr < DashMath.verticalArcLineX(t, anchor, 26f),
                    "capsule inside arc line row " + i);
            ok(cr <= margin - 24f + 0.001f,
                    "capsule clear of edge row " + i);
            ok(DashMath.verticalArcLineX(t, anchor, 26f) + 11f <= margin,
                    "arc line + ticks clear of edge row " + i);
            if (i < 4) ok(cr > prevRight || i == 0,
                    "capsules stagger outward toward middle");
            prevRight = cr;
        }
        // idle fill floor clearly visible, moving level untouched
        ok(DashMath.arcFillDisplayLevel(0.04f, 0f) >= 0.07f,
                "parked arc fill floor visible");
        ok(DashMath.arcFillDisplayLevel(0.04f, 1f)
                > DashMath.arcFillDisplayLevel(0.04f, 0f),
                "parked arc fill breathes");
        close(DashMath.arcFillDisplayLevel(0.69f, 0f), 0.69, 0.001,
                "moving arc fill untouched");
        ok(DashMath.arcFillDisplayLevel(Float.NaN, Float.NaN) >= 0.07f
                && DashMath.arcFillDisplayLevel(2f, 0f) <= 1f,
                "arc fill display garbage-safe");
        // gauge arc restored to v2.7 original: 135deg start,
        // 270deg sweep, bottom gap; 0 bottom-left, half at top,
        // max bottom-right
        close(DashMath.GAUGE_START_DEG, 135, 0.001,
                "gauge arc starts bottom-left");
        close(DashMath.GAUGE_SWEEP_DEG, 270, 0.001,
                "gauge arc sweeps 270");
        close(DashMath.gaugeAngleAt(0f), 135, 0.001,
                "gauge ratio 0 at bottom-left");
        close(DashMath.gaugeAngleAt(0.5f), 270, 0.001,
                "gauge half at top");
        close(DashMath.gaugeAngleAt(1f), 405, 0.001,
                "gauge max at bottom-right");
        close(DashMath.gaugeAngleAt(2f), 405, 0.001,
                "gauge ratio clamped high");
        close(DashMath.gaugeAngleAt(-1f), 135, 0.001,
                "gauge ratio clamped low");
        ok(DashMath.gaugeAngleAt(0.25f) > DashMath.gaugeAngleAt(0f)
                && DashMath.gaugeAngleAt(0.75f)
                > DashMath.gaugeAngleAt(0.25f),
                "gauge angle monotonic with speed");

        // v2.10 side-card column: pitch > card height (guaranteed
        // gap) and the column fits above the bottom bar at every
        // landscape size / menu state (user screenshot: right
        // 航向/海拔/G值 cards overlapped on 2048x930)
        float[][] cardSizes = {{2048, 930}, {2400, 1080}, {1920, 864},
                {1600, 720}, {1280, 720}, {2048, 700}};
        for (float[] wh : cardSizes) {
            for (float menu = 0; menu <= 1.01f; menu += 0.5f) {
                float[] lay = DashMath.dashLayout(wh[0], wh[1],
                        0, 0, 0, 0, menu);
                float ah = wh[1];
                float[] col = DashMath.sideCardLayout(ah, lay[3], menu,
                        lay[6]);
                ok(col[1] > col[2] + 4,
                        "card pitch exceeds height " + wh[0] + "x" + wh[1]
                                + " menu " + menu);
                ok(col[3] >= 8 * lay[3] - 0.01,
                        "card gap at least 8s");
                float colBottom = col[0] + 2 * col[1] + col[2];
                ok(colBottom <= lay[6] - 10 * lay[3],
                        "card column clears bottom bar " + wh[0] + "x"
                                + wh[1] + " menu " + menu + ": "
                                + colBottom + " vs " + lay[6]);
                ok(col[0] >= 80 * lay[3],
                        "card column below top pills");
            }
        }
        // cutout insets: column still fits
        {
            float[] lay = DashMath.dashLayout(2048, 930, 90, 40, 0, 30, 0);
            float[] col = DashMath.sideCardLayout(900, lay[3], 0,
                    lay[6]);
            ok(col[1] > col[2], "cutout card pitch");
            ok(col[0] + 2 * col[1] + col[2] <= lay[6],
                    "cutout column fits");
        }
        // accel readout never "-0.0"
        ok("+0.0 km/h/s".equals(DashMath.fmtAccelKmhS(-0.01f)),
                "fmtAccel -0.01 -> +0.0");
        ok("+0.0 km/h/s".equals(DashMath.fmtAccelKmhS(0f)),
                "fmtAccel 0");
        ok("-3.2 km/h/s".equals(DashMath.fmtAccelKmhS(-3.24f)),
                "fmtAccel negative");
        ok("+14.2 km/h/s".equals(DashMath.fmtAccelKmhS(14.24f)),
                "fmtAccel positive");
        ok("+0.0 km/h/s".equals(DashMath.fmtAccelKmhS(Float.NaN)),
                "fmtAccel NaN safe");

        // ---- v2.13 map chrome layout: pairwise non-overlap ----
        // {w, h, density} common landscape phones incl. user's
        float[][] chromeSizes = {{2048, 930, 2.2f}, {2400, 1080, 2.6f},
                {1920, 1080, 2.4f}, {1600, 720, 2.0f}, {1280, 720, 1.5f}};
        for (float[] sz : chromeSizes) {
            float w = sz[0], h = sz[1], den = sz[2];
            float cabinW = Math.min(w * 0.44f, h * 0.97f);
            for (int mode = 0; mode < 4; mode++) {
                boolean scatter = mode >= 2;
                boolean minimal = mode % 2 == 1;
                for (int g = 0; g < 2; g++) {
                    boolean gaode = g == 0;
                    float ctlRight = scatter ? w - 8f * den
                            : w - 10f * den - cabinW - 12f * den;
                    DashMath.MapChrome mc = DashMath.mapChromeLayout(
                            w, h, 0, 0, 0, 0, den, scatter, minimal,
                            gaode, cabinW, ctlRight);
                    String tag = (int) w + "x" + (int) h + " mode" + mode
                            + (gaode ? " gaode" : " osm");
                    for (int i = 0; i < DashMath.CH_COUNT; i++) {
                        float[] a = mc.r[i];
                        if (a[2] <= a[0] || a[3] <= a[1]) continue;
                        ok(a[0] >= -0.5f && a[1] >= -0.5f
                                        && a[2] <= w + 0.5f
                                        && a[3] <= h + 0.5f,
                                tag + " rect" + i + " in safe area");
                        for (int j = i + 1; j < DashMath.CH_COUNT; j++) {
                            float[] b = mc.r[j];
                            if (b[2] <= b[0] || b[3] <= b[1]) continue;
                            boolean overlap = a[0] < b[2] - 0.5f
                                    && b[0] < a[2] - 0.5f
                                    && a[1] < b[3] - 0.5f
                                    && b[1] < a[3] - 0.5f;
                            ok(!overlap, tag + " rect" + i
                                    + " overlaps rect" + j);
                        }
                    }
                    if (scatter && !minimal) {
                        // v2.28 arc block whole at the far right edge,
                        // zoom/回到我 swapped to the arc's left
                        ok(mc.r[DashMath.CH_ARC][2] >= w - 14f * mc.unit,
                                tag + " arc at far right edge");
                        ok(mc.r[DashMath.CH_CONTROL][2]
                                        < mc.r[DashMath.CH_ARC][0],
                                tag + " control left of arc");
                        ok(mc.arcItemH >= 30f * mc.unit,
                                tag + " arc capsules tall: " + mc.arcItemH);
                    }
                    if (scatter && minimal) {
                        ok(mc.r[DashMath.CH_CONTROL][2] == 0,
                                tag + " minimal has no control column");
                        ok(mc.r[DashMath.CH_DISC][2] > mc.r[DashMath.CH_DISC][0]
                                        && mc.r[DashMath.CH_ARC][2]
                                        > mc.r[DashMath.CH_ARC][0],
                                tag + " minimal disc+arc present");
                    }
                }
            }
            // cutout insets: scatter-full still non-overlapping
            DashMath.MapChrome mc = DashMath.mapChromeLayout(
                    w, h, 60, 0, 60, 0, den, true, false, true, cabinW,
                    w - 60 - 8f * den);
            for (int i = 0; i < DashMath.CH_COUNT; i++) {
                float[] a = mc.r[i];
                if (a[2] <= a[0] || a[3] <= a[1]) continue;
                ok(a[0] >= 59.5f && a[2] <= w - 59.5f,
                        (int) w + " cutout rect" + i + " inside insets");
                for (int j = i + 1; j < DashMath.CH_COUNT; j++) {
                    float[] b = mc.r[j];
                    if (b[2] <= b[0] || b[3] <= b[1]) continue;
                    ok(!(a[0] < b[2] - 0.5f && b[0] < a[2] - 0.5f
                                    && a[1] < b[3] - 0.5f
                                    && b[1] < a[3] - 0.5f),
                            (int) w + " cutout rect" + i + "/" + j);
                }
            }
        }

        // ---- v2.20 card text layout: label/value never overlap ----
        for (float cardH : new float[]{36, 40, 44.7f, 50, 60, 80}) {
            for (float s : new float[]{1.5f, 2f, 2.5f, 3f}) {
                float[] ctl = DashMath.cardTextLayout(cardH * s, s);
                float labelBottom = ctl[1] + 0.24f * ctl[0];
                float valueTop = ctl[3] - 0.82f * ctl[2];
                ok(valueTop >= labelBottom + 1.5f * s,
                        "card label/value gap h=" + cardH + " s=" + s
                                + " gap=" + (valueTop - labelBottom) / s);
                ok(ctl[0] >= 10f * s && ctl[2] >= 12.4f * s,
                        "card fonts readable h=" + cardH);
                ok(ctl[3] + 0.24f * ctl[2] < ctl[4],
                        "card value clears progress bar h=" + cardH);
                ok(ctl[1] - 0.82f * ctl[0] >= 2f * s,
                        "card label inside top h=" + cardH);
            }
        }
        // ---- v2.20 pure-dash chrome: cards/compass/bottom clear ----
        float[][] pureSizes = {{2048, 930}, {2400, 1080}, {1920, 1080},
                {1600, 720}, {1280, 720}, {2048, 700}};
        for (float[] wh : pureSizes) {
            for (float menu = 0; menu <= 1.01f; menu += 0.5f) {
                float[] lay = DashMath.dashLayout(wh[0], wh[1],
                        0, 0, 0, 0, menu);
                float s = lay[3], cx = lay[0], cy = lay[1], r = lay[2];
                float[] col = DashMath.sideCardLayout(wh[1], s, menu,
                        lay[6]);
                float cardBottom = col[0] + 2 * col[1] + col[2];
                String tag = (int) wh[0] + "x" + (int) wh[1]
                        + " menu " + menu;
                // style/battery pills end ~66s; cards start below
                ok(col[0] >= 70 * s, tag + " cards below top pills");
                // cards clear the bottom odometer strip (bottomY-15s)
                ok(cardBottom <= lay[6] - 15 * s + 0.5f,
                        tag + " cards clear bottom bar");
                // v2.21 compass strip hugs the top edge: backing
                // 4s..40s, clears the arc-top tick label, the side
                // cards and the corner clock/GPS pills horizontally
                float[] cl = DashMath.compassStripLayout(0, s);
                ok(Math.abs(cl[0] - 4 * s) < 0.01f
                                && Math.abs(cl[2] - 40 * s) < 0.01f,
                        tag + " compass at top edge");
                float strokeW = r * 0.14f;
                float arcLabelY = cy - (r - strokeW * 2.45f);
                ok(cl[2] < arcLabelY - 8 * s,
                        tag + " compass clears arc top label");
                float cardRight = lay[4] + 152 * s;
                ok(cardRight < cx - cl[3] || col[0] > cl[2],
                        tag + " compass clears left cards");
                // clock pill right edge ~84s, GPS pill left edge
                // ~w-173s (13s font, longest 已定位 text)
                ok(cx - cl[3] > 90 * s, tag + " compass clears clock");
                ok(cx + cl[3] < wh[0] - 180 * s,
                        tag + " compass clears GPS pill");
                // bottom trip bar end labels （本次/10km) stay on
                // screen and clear the side-card columns' x-range
                float barX0 = cx - r * 1.28f, barX1 = cx + r * 1.28f;
                ok(barX0 - 40 * s > 0 && barX1 + 48 * s < wh[0],
                        tag + " trip bar labels on screen");
                // legend baseline clamp clears bottom strip
                float legendY = Math.min(cy + r * 0.86f, lay[6] - 25 * s);
                ok(legendY + 3 * s < lay[6] - 15 * s,
                        tag + " legend clears bottom bar");
                // moon heading ticks (ring top) clear the 60 label
                float tickTop = cy - r * 1.16f + 4 * s;
                float moonLabelBottom = cy - (r + r * 0.105f * 2.05f)
                        + 8 * s;
                ok(moonLabelBottom < tickTop,
                        tag + " moon 60 label clears heading ticks");
            }
        }

        // ---- v2.21 trip-progress bar fraction (10 km cycle) ----
        ok(DashMath.tripBarFrac(0) == 0f, "trip bar empty at 0");
        ok(Math.abs(DashMath.tripBarFrac(3390) - 0.339f) < 0.001f,
                "trip bar 3.39km ~34%");
        ok(Math.abs(DashMath.tripBarFrac(9999) - 0.9999f) < 0.001f,
                "trip bar near full at 9.999km");
        ok(DashMath.tripBarFrac(10000) == 0f, "trip bar wraps at 10km");
        ok(Math.abs(DashMath.tripBarFrac(12340) - 0.234f) < 0.001f,
                "trip bar second cycle");
        ok(DashMath.tripBarFrac(-5) == 0f
                        && DashMath.tripBarFrac(Double.NaN) == 0f,
                "trip bar bad input empty");
        // compass layout respects cutout inset
        float[] cl2 = DashMath.compassStripLayout(60, 2.5f);
        ok(Math.abs(cl2[0] - 70f) < 0.01f
                        && Math.abs(cl2[2] - 160f) < 0.01f,
                "compass below cutout inset");


        // ---- v2.22 pure layout: handle|data|dial|curves disjoint ----
        float[][] v222Sizes = {{2048,930},{2400,1080},{1920,1080},
                {1600,720},{1280,720},{2048,700}};
        for (float[] sz : v222Sizes) {
            float[] pl = DashMath.pureLayout(sz[0], sz[1], 0, 0, 0, 0);
            String tag = (int) sz[0] + "x" + (int) sz[1];
            ok(pl[DashMath.PL_HANDLE_R] <= pl[DashMath.PL_DATA_L],
                    tag + " handle left of data column");
            float arcL = pl[DashMath.PL_CX] - pl[DashMath.PL_R] * 1.32f;
            float arcR = pl[DashMath.PL_CX] + pl[DashMath.PL_R] * 1.32f;
            ok(arcL >= pl[DashMath.PL_DATA_R], tag + " dial clears data");
            ok(arcR <= pl[DashMath.PL_CURVE_L], tag + " dial clears curves");
            ok(pl[DashMath.PL_CURVE_R] <= sz[0], tag + " curves on screen");
            ok(pl[DashMath.PL_CY] - pl[DashMath.PL_R] * 1.16f >= 0,
                    tag + " moon ring below top edge");
            ok(pl[DashMath.PL_DATA_B] <= sz[1]
                    && pl[DashMath.PL_CURVE_B] <= sz[1],
                    tag + " columns inside height");
            float[] col = DashMath.dataColumnLayout(
                    pl[DashMath.PL_DATA_B] - pl[DashMath.PL_DATA_T],
                    pl[DashMath.PL_S], 6);
            float rowsEnd = col[1] + col[2] * 5 + col[3];
            ok(rowsEnd <= pl[DashMath.PL_DATA_B] - pl[DashMath.PL_DATA_T] + 1,
                    tag + " 6 data rows fit column");
            ok(col[2] >= col[3] + col[4] - 0.01f, tag + " row gap kept");
        }
        // cutout inset shifts handle/data right, still disjoint
        float[] plc = DashMath.pureLayout(2048, 930, 90, 0, 0, 0);
        ok(plc[DashMath.PL_HANDLE_L] == 90
                && plc[DashMath.PL_CX] - plc[DashMath.PL_R] * 1.32f
                        >= plc[DashMath.PL_DATA_R],
                "cutout inset respected");

        // ---- v2.22 drawer state machine ----
        DashMath.DrawerState dr = new DashMath.DrawerState();
        ok(!dr.isOpen(), "drawer starts closed");
        ok(dr.toggle(1000) && dr.isOpen(), "handle tap opens");
        ok(!dr.tick(1000 + 3499), "no auto-hide before 3.5s");
        dr.interact(4500);
        ok(!dr.tick(4500 + 3499), "interaction extends deadline");
        ok(dr.tick(4500 + 3500) && !dr.isOpen(), "auto-retracts at 3.5s idle");
        dr.open(10000);
        dr.select();
        ok(!dr.isOpen(), "selecting an item retracts");
        dr.open(20000);
        dr.close();
        ok(!dr.isOpen(), "tap outside closes");
        dr.setPinned(true, 30000);
        ok(dr.isOpen() && !dr.tick(30000 + 60000), "pinned stays open");
        dr.close(); dr.select();
        ok(dr.isOpen(), "pinned ignores close/select");
        dr.setPinned(false, 40000);
        ok(dr.tick(40000 + 3500) && !dr.isOpen(),
                "unpin resumes auto-hide");

        // ---- v2.22 curve buffer ----
        DashMath.CurveBuffer cb = new DashMath.CurveBuffer(600);
        for (int i = 0; i < 700; i++) cb.push(i);
        ok(cb.count() == 600, "curve buffer caps at capacity");
        ok(cb.get(0) == 100 && cb.latest() == 699,
                "curve buffer keeps newest 60s in order");
        ok(cb.peak() == 699 && cb.peakAbs() == 699, "curve peaks");
        cb.push(Float.NaN);
        ok(cb.latest() == 699, "NaN sample holds previous, no tear");
        DashMath.CurveBuffer lean = new DashMath.CurveBuffer(10);
        lean.push(-30); lean.push(12); lean.push(0);
        ok(lean.peakAbs() == 30, "lean peak is absolute");
        ok(DashMath.curveNorm(0, -45, 45) == 0.5f, "zero centred");
        ok(DashMath.curveNorm(99, 0, 60) == 1f
                && DashMath.curveNorm(-5, 0, 60) == 0f,
                "curve norm clamps");
        ok(DashMath.curveDeadband(0.3f, 0.6f) == 0f
                && DashMath.curveDeadband(2f, 0.6f) == 2f
                && DashMath.curveDeadband(Float.NaN, 0.6f) == 0f,
                "parked deadband rests flat");


        // ---- v2.62 top nav bar summon (bracket blocks left) ----
        // top-centre zone only: centre x, y within 28dp of top
        ok(DashMath.navTopStart(1024, 0, 2048, 0, 2.5f)
                && DashMath.navTopStart(1024 + 76 * 2.5f, 28 * 2.5f,
                        2048, 0, 2.5f),
                "top-centre zone summons (28dp tall, +-76dp wide)");
        ok(!DashMath.navTopStart(1024, 28 * 2.5f + 1, 2048, 0, 2.5f)
                && !DashMath.navTopStart(60, 10, 2048, 0, 2.5f)
                && !DashMath.navTopStart(1988, 10, 2048, 0, 2.5f),
                "below zone / far left / far right never summon");
        ok(DashMath.navTopStart(1024, 90 + 70, 2048, 90, 2.5f)
                && !DashMath.navTopStart(1024, 90 + 71, 2048, 90, 2.5f),
                "top zone shifts with cutout inset");
        ok(DashMath.navTopSwipeOpens(10, 70, 2.5f),
                "decisive downward top swipe opens");
        ok(!DashMath.navTopSwipeOpens(0, 69, 2.5f)
                && !DashMath.navTopSwipeOpens(90, 80, 2.5f)
                && !DashMath.navTopSwipeOpens(0, -80, 2.5f),
                "short/horizontal/upward top moves do not open");
        // nav position setting: default top, left restores rail
        ok(DashMath.clampNavPosition(DashMath.NAV_POS_LEFT)
                        == DashMath.NAV_POS_LEFT
                && DashMath.clampNavPosition(DashMath.NAV_POS_TOP)
                        == DashMath.NAV_POS_TOP
                && DashMath.clampNavPosition(99)
                        == DashMath.NAV_POS_TOP
                && DashMath.clampNavPosition(-1)
                        == DashMath.NAV_POS_TOP
                && DashMath.NAV_POS_NAMES[DashMath.NAV_POS_LEFT]
                        .equals("左边")
                && DashMath.NAV_POS_NAMES[DashMath.NAV_POS_TOP]
                        .equals("上面"),
                "nav position left/top, unknown falls back to top");
        // left summon: far-left 24dp zone only
        ok(DashMath.navEdgeStart(0, 0, 2.5f)
                && DashMath.navEdgeStart(24 * 2.5f, 0, 2.5f)
                && !DashMath.navEdgeStart(24 * 2.5f + 1, 0, 2.5f)
                && !DashMath.navEdgeStart(1024, 0, 2.5f),
                "left-edge zone summons (24dp wide)");
        ok(DashMath.navEdgeStart(90 + 60, 90, 2.5f)
                && !DashMath.navEdgeStart(90 + 61, 90, 2.5f),
                "left zone shifts with cutout inset");
        ok(DashMath.navEdgeSwipeOpens(70, 10, 2.5f)
                && !DashMath.navEdgeSwipeOpens(69, 0, 2.5f)
                && !DashMath.navEdgeSwipeOpens(80, 90, 2.5f)
                && !DashMath.navEdgeSwipeOpens(-80, 0, 2.5f),
                "decisive rightward edge swipe opens, others not");
        // left rail rect flush left, 58dp, full height; icons fit
        float[] lr = DashMath.navLeftRailRect(930, 2.6f);
        ok(lr[0] == 0 && lr[1] == 0 && lr[3] == 930
                && Math.abs(lr[2] - 58 * 2.6f) < 0.01f,
                "left rail flush left, 58dp wide, full height");
        for (float[] sz : new float[][]{{930, 2.6f},
                {720, 2.2f}, {540, 2.0f}, {360, 1.8f}}) {
            float[] fit = DashMath.navLeftRailFit(sz[0], sz[1], 4);
            ok(fit[2] <= sz[0] - 16 * sz[1] + 0.01f
                    && fit[0] >= 22 * sz[1]
                    && fit[0] <= 44 * sz[1] + 0.01f,
                    "left rail icons fit height h=" + sz[0]);
        }
        DashMath.DrawerState rail = new DashMath.DrawerState();
        rail.openFor(1000, 4500);
        ok(rail.isOpen() && !rail.tick(5499) && rail.tick(5500),
                "double-tap peek holds 4.5s then retracts");
        // v2.63 compass: strip hugs top edge, never pushed
        // down for the nav bar (DashView hides it while open)
        float[] comp0 = DashMath.compassStripLayout(0, 2.58f);
        ok(comp0[0] < 12f * 2.58f && comp0[2] > comp0[0]
                && comp0[1] > comp0[0] && comp0[1] < comp0[2],
                "v2.63 compass strip at top edge, not pushed");

        // ---- v2.23 guide lines ----
        float[] gp = DashMath.guideLinePoints(200, 300, 2.5f);
        ok(gp[0] < 200 && gp[1] == 300, "guide node at row left edge");
        ok(gp[2] < gp[0] && gp[3] == gp[1], "elbow left of node, row height");
        ok(gp[4] < gp[2] && gp[5] < gp[3], "bend up-left of elbow");
        ok(gp[6] == gp[4] && gp[7] < gp[5], "tip straight above bend (fading rise)");
        ok(gp[4] >= 200 - 34 * 2.5f, "guide stays inside gutter");
        ok(DashMath.guideFadeAlpha(0) == 1f
                && DashMath.guideFadeAlpha(1) == 0f
                && DashMath.guideFadeAlpha(0.5f) < DashMath.guideFadeAlpha(0.25f),
                "guide fade bright at bend, vanished at tip, monotonic");
        ok(DashMath.guideFadeWidth(1, 4f) < DashMath.guideFadeWidth(0, 4f),
                "guide width tapers to hairline");
        float[] pulse0 = DashMath.guidePulse(gp, 0f);
        float[] pulseMid = DashMath.guidePulse(gp, 0.5f);
        float[] pulseEnd = DashMath.guidePulse(gp, 0.999f);
        ok(pulse0[0] == gp[0] && pulse0[2] == 1f, "pulse starts at node bright");
        ok(pulseMid[0] < gp[0] && pulseMid[2] > 0f, "pulse travels left/up");
        ok(pulseEnd[2] < 0.05f, "pulse fades out at tip");
        ok(DashMath.themeAccent(DashMath.STYLE_MOON, 0, false) == 0xFF9FD0FF
                && DashMath.themeAccent(DashMath.STYLE_SPEED, 0, false) == 0xFFFFC400
                && DashMath.themeAccent(DashMath.STYLE_CLASSIC, 0, false) == 0xFF22E6A8,
                "guide theme colour follows style");
        ok(DashMath.themeAccent(DashMath.STYLE_SPEED, 0.9f, false) == 0xFFFF5252
                && DashMath.themeAccent(DashMath.STYLE_MOON, 0, true) == 0xFFFF5252,
                "braking/overspeed redden guide lines");

        // ---- v2.23 speed baseline ----
        ok(DashMath.speedBaselineY(0, 120, 500, 160) == 500f,
                "parked speed rests exactly on baseline");
        ok(DashMath.speedBaselineY(120, 120, 500, 160) == 340f
                && DashMath.speedBaselineY(240, 120, 500, 160) == 340f,
                "full scale rises amp above baseline, spikes clamped");
        ok(DashMath.speedBaselineY(60, 120, 500, 160) == 420f,
                "half speed half rise");
        // baseline band is a slim middle band, empty above/below
        float[] plb = DashMath.pureLayout(2048, 930, 0, 0, 0, 0);
        ok(plb[DashMath.PL_CURVE_T] > 930 * 0.25f
                && plb[DashMath.PL_CURVE_B] < 930 * 0.78f,
                "baseline band leaves big empty areas");
        ok(plb[DashMath.PL_DATA_L] - plb[DashMath.PL_HANDLE_L] >= 30f,
                "guide gutter reserved left of data");


        // ---- v2.24 tray lines + module selection + flush rail ----
        float[] tp = DashMath.trayLinePoints(100, 300, 380, 2.5f);
        ok(tp[0] == 100 && tp[1] < 300, "tray tail above-left");
        ok(tp[2] > tp[0] && tp[3] == 300 && tp[5] == 300,
                "tray flat run perfectly level under number");
        ok(tp[4] == 480, "tray ends at row right edge");
        ok(DashMath.moduleOn(DashMath.MODULE_ALL, DashMath.MOD_G)
                && !DashMath.moduleOn(0, DashMath.MOD_G)
                && DashMath.moduleCount(DashMath.MODULE_ALL,
                        DashMath.MOD_TRIP, DashMath.MOD_AVG) == 2,
                "module mask bits");
        // centred column: fewer rows => group floats to middle,
        // everything inside the column, rows never overlap
        for (int rows = 0; rows <= 6; rows++) {
            float[] cc = DashMath.centeredColumnLayout(890, 2.5f, rows);
            float groupH = cc[0] + (rows > 0
                    ? cc[4] + rows * cc[3] + (rows - 1) * cc[4] : 0);
            ok(cc[5] >= 0 && cc[5] + groupH <= 890.5f,
                    "centred group inside column rows=" + rows);
            ok(Math.abs(cc[5] - (890 - groupH) / 2f) < 1f,
                    "group vertically centred rows=" + rows);
            ok(cc[2] >= cc[3] + cc[4] - 0.01f,
                    "pitch clears row height rows=" + rows);
        }
        float[] full6 = DashMath.centeredColumnLayout(890, 2.5f, 6);
        float[] few2 = DashMath.centeredColumnLayout(890, 2.5f, 2);
        ok(few2[5] > full6[5] + 50f,
                "fewer modules sit lower (centred), not top-stuck");
        // v2.62 top bar flush with the top edge, centred,
        // icons in a row; speed/compass-chip clear on map page
        float[] rr = DashMath.navTopBarRect(2048, 0, 0, 2.6f, 4);
        ok(rr[1] == 0 && Math.abs(rr[3] - 56 * 2.6f) < 0.01f
                && Math.abs((rr[0] + rr[2]) / 2f - 1024f) < 0.01f
                && Math.abs(rr[2] - rr[0] - 248 * 2.6f) < 0.01f,
                "top bar flush top, centred, 248dp wide");
        float[] rrc = DashMath.navTopBarRect(2048, 90, 0, 2.6f, 4);
        ok(rrc[0] >= 90 && rrc[2] <= 2048 && rrc[1] == 0,
                "top bar inside safe width with cutout inset");
        for (float[] sz : new float[][]{{2048, 2.6f},
                {1600, 2.2f}, {1280, 2.0f}, {960, 1.8f}}) {
            float[] bar = DashMath.navTopBarRect(sz[0], 0, 0,
                    sz[1], 4);
            ok(bar[0] >= 0 && bar[2] <= sz[0] && bar[1] == 0,
                    "top bar inside screen w=" + sz[0]);
            float[] fit = DashMath.navTopBarFit(bar[2] - bar[0],
                    sz[1], 4);
            ok(fit[3] <= bar[2] - bar[0] - 16 * sz[1] + 0.01f
                    && fit[0] >= 40 * sz[1]
                    && fit[1] <= 44 * sz[1] + 0.01f,
                    "top bar icons fit, tappable w=" + sz[0]);
        }
        ok(DashMath.navRailItemCount(1) == 4
                && DashMath.navRailItemCount(0) == 4,
                "v2.28 slim bar counts pure4/map4 style both");
        // map page: bar clears compass chip + speed cabin/disc
        DashMath.MapChrome mcBar = DashMath.mapChromeLayout(
                2048, 930, 0, 0, 0, 0, 2.6f, true, false, true,
                700, 2048 - 8f * 2.6f, 6);
        ok(mcBar.r[DashMath.CH_COMPASS][2] < rr[0],
                "v2.62 top bar clear of map compass chip");
        ok(mcBar.r[DashMath.CH_DISC][1] > rr[3],
                "v2.62 top bar clear of scatter speed disc");
        DashMath.MapChrome mcCab = DashMath.mapChromeLayout(
                2048, 930, 0, 0, 0, 0, 2.6f, false, false, true,
                700, 1300, 6);
        float cabinCx = (mcCab.r[DashMath.CH_CABIN][0]
                + mcCab.r[DashMath.CH_CABIN][2]) / 2f;
        ok(rr[2] < cabinCx,
                "v2.62 top bar clear of cabin speed centre");
        // map chrome: no dock rect, modules use freed bottom
        // space; v2.27 纯仪表 pill gone, follow bottom-left
        DashMath.MapChrome mc24 = DashMath.mapChromeLayout(
                2048, 930, 0, 0, 0, 0, 2.2f, true, false, true,
                700, 2048 - 8f * 2.2f, 3);
        ok(mc24.r[DashMath.CH_DOCK][2] == 0, "dock rect gone");
        ok(mc24.r[DashMath.CH_FOLLOW][0] < 40f * 2.2f
                && mc24.r[DashMath.CH_FOLLOW][3]
                        > 930 - 30f * 2.2f,
                "follow bottom-left in freed space, no pill");
        // v2.29: bottom address/weather capsule removed — its
        // layout slot stays empty in every layout/tier, follow
        // keeps the bottom-left row, no hole is reserved for it
        ok(mc24.r[DashMath.CH_ADDRESS][2] == 0
                        && mc24.r[DashMath.CH_ADDRESS][3] == 0,
                "v2.29 address capsule slot empty (scatter full)");
        for (boolean sc : new boolean[]{true, false})
            for (boolean mn : new boolean[]{true, false}) {
                DashMath.MapChrome mcA = DashMath.mapChromeLayout(
                        2048, 930, 0, 0, 0, 0, 2.2f, sc, mn, true,
                        700, 2048 - 8f * 2.2f, 6);
                ok(mcA.r[DashMath.CH_ADDRESS][2] == 0,
                        "v2.29 no address rect scatter=" + sc
                                + " minimal=" + mn);
            }
        // fewer arc rows => arc span shrinks and centres
        DashMath.MapChrome mcArc6 = DashMath.mapChromeLayout(
                2048, 930, 0, 0, 0, 0, 2.2f, true, true, true,
                700, 2048 - 8f * 2.2f, 6);
        DashMath.MapChrome mcArc2 = DashMath.mapChromeLayout(
                2048, 930, 0, 0, 0, 0, 2.2f, true, true, true,
                700, 2048 - 8f * 2.2f, 2);
        ok(mcArc2.arcBottom - mcArc2.arcTop
                        < mcArc6.arcBottom - mcArc6.arcTop,
                "fewer arc rows, shorter span");
        ok(Math.abs((mcArc2.arcTop + mcArc2.arcBottom) / 2f
                        - (mcArc6.arcTop + mcArc6.arcBottom) / 2f) < 60f,
                "arc span stays centred");
        // curve band centred vertically
        ok(Math.abs((plb[DashMath.PL_CURVE_T]
                        + plb[DashMath.PL_CURVE_B]) / 2f - 465f) < 2f,
                "speed curve band vertically centred");
        ok(Math.abs(DashMath.speedBaselineCenterY(
                        plb[DashMath.PL_CURVE_T],
                        plb[DashMath.PL_CURVE_B]) - 465f) < 2f,
                "v2.26 baseline exactly at vertical centre");

        // ---- v2.29 module transparency alpha mapping ----
        ok(DashMath.MODULE_TRANSPARENCY_DEFAULT == 45,
                "module transparency default 45");
        ok(DashMath.clampModuleTransparency(-5) == 0
                        && DashMath.clampModuleTransparency(145) == 100
                        && DashMath.clampModuleTransparency(45) == 45,
                "module transparency clamp 0..100");
        // box alpha: 0 = original alpha, 100 = gone, monotonic
        // non-increasing across the whole slider range, for both
        // an opaque base (green buttons) and a glass base
        for (int base : new int[]{255, 245, 140, 115, 0}) {
            ok(DashMath.moduleBoxAlpha(base, 0) == base,
                    "box alpha at transparency 0 = base " + base);
            ok(DashMath.moduleBoxAlpha(base, 100) == 0,
                    "box alpha at transparency 100 = 0, base " + base);
            int prevAlpha = Integer.MAX_VALUE;
            for (int t = 0; t <= 100; t += 5) {
                int a = DashMath.moduleBoxAlpha(base, t);
                ok(a <= prevAlpha && a >= 0 && a <= base,
                        "box alpha monotonic base=" + base + " t=" + t);
                prevAlpha = a;
            }
        }
        // default 45 keeps 55% of the original box alpha
        close(DashMath.moduleBoxAlphaFactor(45), 0.55, 1e-6,
                "default factor 0.55");
        ok(DashMath.moduleBoxAlpha(255, 45) == 140,
                "green button 255 -> 140 at default");
        ok(DashMath.moduleBoxAlpha(140, 45) == 77,
                "top capsule 140 -> 77 at default");
        ok(DashMath.moduleBoxAlpha(115, 45) == 63,
                "arc capsule 115 -> 63 at default");
        ok(DashMath.moduleBoxAlpha(242, 45) == 133,
                "cabin backing 242 -> 133 at default");
        // out-of-range slider values clamp, base alpha clamps
        ok(DashMath.moduleBoxAlpha(255, -20) == 255
                        && DashMath.moduleBoxAlpha(255, 200) == 0
                        && DashMath.moduleBoxAlpha(999, 0) == 255
                        && DashMath.moduleBoxAlpha(-9, 0) == 0,
                "box alpha inputs clamped");
        // text/icon alpha is constant at every setting
        for (int t = -10; t <= 110; t += 10)
            ok(DashMath.moduleTextAlpha(t) == 255,
                    "text alpha constant 255 at t=" + t);

        // ---- v2.30 rectangular tunnel ----
        float prevHw = -1;
        for (int i = 0; i <= 10; i++) {
            float[] rf = DashMath.rectTunnelFrame(i / 10f, 2048, 930);
            ok(rf[0] > prevHw && rf[1] > 0
                    && Math.abs(rf[0] / rf[1] - 2048f / 930f) < 0.01f,
                    "rect frames expand, screen aspect kept");
            ok(rf[2] >= 0f && rf[2] <= 1f && rf[3] >= 0f,
                    "rect frame alpha/corner bounded");
            prevHw = rf[0];
        }
        ok(DashMath.rectTunnelFrame(0f, 2048, 930)[0] < 2048 * 0.1f
                && DashMath.rectTunnelFrame(1f, 2048, 930)[0] > 2048 * 0.5f,
                "rect tunnel centre-small to past-screen large");
        ok(DashMath.tunnelRingParams(0, 0, 0, 1f)[0] < 0.2f
                && DashMath.tunnelRingParams(60, 10, 0.8f, 1f)[0]
                        > DashMath.tunnelRingParams(0, 0, 0, 1f)[0] * 3f,
                "tunnel parked slow, accelerating fast");

        // perspective: far spacing compressed, near spacing wide
        float gapFar = DashMath.rectTunnelFrame(0.2f, 2048, 930)[0]
                - DashMath.rectTunnelFrame(0.1f, 2048, 930)[0];
        float gapNear = DashMath.rectTunnelFrame(0.95f, 2048, 930)[0]
                - DashMath.rectTunnelFrame(0.85f, 2048, 930)[0];
        ok(gapNear > gapFar * 3f,
                "perspective near-large far-small spacing");
        ok(DashMath.rectTunnelFrame(0.5f, 2048, 930)[0]
                < 2048 * 0.25f, "mid-depth frame still small (depth)");

        // ---- v2.32 circular tunnel same scale as rect ----
        float[] cf0 = DashMath.circleTunnelFrame(0f, 2048, 930);
        float[] cf1 = DashMath.circleTunnelFrame(1f, 2048, 930);
        float[] cf9 = DashMath.circleTunnelFrame(0.9f, 2048, 930);
        ok(cf0[0] < 930 * 0.15f && cf1[0] > 2048 * 0.55f,
                "circle tunnel centre-small to past-corners large");
        ok(Math.abs(cf1[0] - Math.hypot(2048, 930) / 2
                * (DashMath.rectTunnelFrame(1f, 2048, 930)[0] / 1024f)) < 2f,
                "circle outer ring matches rect frame corner scale");
        ok(cf9[1] > 0.15f, "circle rings fade late, survive to edge");
        float cgFar = DashMath.circleTunnelFrame(0.2f, 2048, 930)[0]
                - DashMath.circleTunnelFrame(0.1f, 2048, 930)[0];
        float cgNear = DashMath.circleTunnelFrame(0.95f, 2048, 930)[0]
                - DashMath.circleTunnelFrame(0.85f, 2048, 930)[0];
        ok(cgNear > cgFar * 3f, "circle perspective spacing compressed far");

        // ---- v2.34 tunnels restored / centred ----
        // rect tunnel original: born small at centre vanishing
        // point (asserted above: age0 halfW < 10% of width);
        // circle tunnel centred on the digit: born small at
        // the same centre, expanding past the corners
        ok(DashMath.circleTunnelFrame(0f, 2048, 930)[0]
                        < 930 * 0.15f
                && DashMath.rectTunnelFrame(0f, 2048, 930)[0]
                        < 2048 * 0.1f,
                "rect+circle tunnels born small at centre");
        // pure layout: digit/dial/tunnel centre = screen centre
        for (float[] sz : v222Sizes) {
            float[] pl = DashMath.pureLayout(sz[0], sz[1], 0, 0, 0, 0);
            String tag = (int) sz[0] + "x" + (int) sz[1];
            ok(Math.abs(pl[DashMath.PL_CX] - sz[0] / 2f) < 0.6f
                    && Math.abs(pl[DashMath.PL_CY] - sz[1] / 2f) < 0.6f,
                    tag + " dial centre at screen centre");
            ok(pl[DashMath.PL_CX] - pl[DashMath.PL_R] * 1.32f
                            >= pl[DashMath.PL_DATA_R]
                    && pl[DashMath.PL_CX] + pl[DashMath.PL_R] * 1.32f
                            <= pl[DashMath.PL_CURVE_L],
                    tag + " centred dial still clears data/curves");
        }
        // cutout: centre of the safe area, still disjoint
        float[] plc2 = DashMath.pureLayout(2048, 930, 90, 0, 0, 0);
        ok(Math.abs(plc2[DashMath.PL_CX] - (90 + (2048 - 90) / 2f)) < 0.6f
                && plc2[DashMath.PL_CX] - plc2[DashMath.PL_R] * 1.32f
                        >= plc2[DashMath.PL_DATA_R],
                "cutout: dial at safe-area centre, clears data");

        // ---- v2.44 unified frame geometry ----
        // canonical shape: aspect + corner scale together at
        // every scale (drum wave = tunnel frame shape)
        for (float k : new float[]{0.2f, 0.64f, 1f, 1.2f}) {
            float[] fs = DashMath.frameShape(2048, 930, k);
            ok(Math.abs(fs[0] / fs[1] - 2048f / 930f) < 0.01f
                    && Math.abs(fs[2]
                            - 930f * DashMath.FRAME_CORNER_FRAC * k)
                            < 0.01f,
                    "frame shape aspect+corner scale together k=" + k);
        }
        // rect tunnel frame IS the canonical shape at tunnelScale
        for (float age : new float[]{0f, 0.37f, 0.8f, 1f}) {
            float[] rf2 = DashMath.rectTunnelFrame(age, 2048, 930);
            float[] fs2 = DashMath.frameShape(2048, 930,
                    DashMath.tunnelScale(age));
            ok(Math.abs(rf2[0] - fs2[0]) < 0.01f
                    && Math.abs(rf2[1] - fs2[1]) < 0.01f
                    && Math.abs(rf2[3] - fs2[2]) < 0.01f,
                    "rect tunnel = canonical frame age=" + age);
            // circle tunnel radius = frame corner distance at
            // the same scale (same centre, same depth)
            float[] cf2 = DashMath.circleTunnelFrame(age, 2048, 930);
            ok(Math.abs(cf2[0] - Math.hypot(1024, 465)
                    * DashMath.tunnelScale(age)) < 0.5f,
                    "circle tunnel same scale age=" + age);
        }
        // border tidy: frames fade near the border only
        ok(DashMath.frameEdgeFade(0.5f) == 1f
                && DashMath.frameEdgeFade(0.86f) == 1f
                && DashMath.frameEdgeFade(1f) < 0.35f
                && DashMath.frameEdgeFade(1.02f)
                        <= DashMath.frameEdgeFade(1f)
                && !Float.isNaN(DashMath.frameEdgeFade(Float.NaN)),
                "frame edge fade near border");
        ok(!Float.isNaN(DashMath.frameShape(
                        Float.NaN, -5f, Float.NaN)[0])
                && DashMath.tunnelScale(Float.NaN) > 0f,
                "frame geometry NaN safe");

        System.out.println("DashMathTest OK (" + checks + " checks)");
    }
}
