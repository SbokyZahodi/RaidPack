package com.raidpack.anim;

import com.raidpack.anim.AnimMath.Quatd;
import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.HumanoidLocomotion.Input;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Direct Java-to-WebGL visual inspection exporter for Project Y Animation Studio.
 *
 * <p>Simulates the REAL compiled {@link CharacterAnimEngine} at 60 Hz across authentic
 * Minecraft speeds (4.32 m/s walk, 5.61 m/s sprint, 4.32 m/s strafe, 1.30 m/s crouch,
 * jump/landing, watch inspect, rifle low-ready/tac-sprint, and heavy Bulat sprint) and
 * writes BOTH third-person ({@code sampleRenderState}) AND first-person Bodycam
 * ({@code sampleFirstPersonBodyState}) bone transforms directly to JSON so the studio
 * renders 100% identical motion to what runs in Minecraft.</p>
 */
public final class AnimStudioJavaBridge {
    private static final double DT = 1.0 / 60.0;

    private AnimStudioJavaBridge() {
    }

    public static void main(String[] args) throws IOException {
        Path outPath = args.length > 0
                ? Path.of(args[0])
                : Path.of("tools/anim-studio/public/java_clips.json");
        Files.createDirectories(outPath.toAbsolutePath().getParent());

        try (BufferedWriter w = Files.newBufferedWriter(outPath, StandardCharsets.UTF_8)) {
            w.write("{\n");
            w.write("  \"hz\": 60,\n");
            w.write("  \"boneCount\": " + HumanoidSkeleton.BONE_COUNT + ",\n");
            w.write("  \"clips\": [\n");

            writeClip(w, "mc_idle", "MC Стойка (0.0)", CharacterProfile.PLAYER_STALKER,
                    0.0, 0.0, false, false, true, null, false, false, 60, 120, false);
            w.write(",\n");
            writeClip(w, "mc_walk", "MC Ходьба W (→ 1.55)", CharacterProfile.PLAYER_STALKER,
                    0.0, 4.32, false, false, true, null, false, false, 90, 120, false);
            w.write(",\n");
            writeClip(w, "mc_sprint", "MC Лёгкий бег / Shift+W (→ 3.25)", CharacterProfile.PLAYER_STALKER,
                    0.0, 5.61, true, false, false, null, false, false, 90, 120, false);
            w.write(",\n");
            writeClip(w, "mc_strafe_r", "MC Стрейф A/D (→ 1.40)", CharacterProfile.PLAYER_STALKER,
                    4.32, 0.0, false, false, true, null, false, false, 90, 120, false);
            w.write(",\n");
            writeClip(w, "mc_back", "MC Назад S (→ 1.27)", CharacterProfile.PLAYER_STALKER,
                    0.0, -3.55, false, false, true, null, false, false, 90, 120, false);
            w.write(",\n");
            writeClip(w, "mc_crouch", "MC Присед (→ 1.05)", CharacterProfile.PLAYER_STALKER,
                    0.0, 1.30, false, true, true, null, false, false, 90, 120, false);
            w.write(",\n");
            writeClip(w, "mc_jump", "MC Прыжок + посадка", CharacterProfile.PLAYER_STALKER,
                    0.0, 4.32, false, false, false, null, false, true, 60, 140, false);
            w.write(",\n");
            writeClip(w, "mc_watch", "MC Осмотр часов O", CharacterProfile.PLAYER_STALKER,
                    0.0, 3.20, false, false, true, null, true, false, 70, 120, false);
            w.write(",\n");
            writeClip(w, "mc_rifle_low", "MC Автомат ходьба", CharacterProfile.PLAYER_STALKER,
                    0.0, 4.32, false, false, true, "low_ready", false, false, 90, 120, false);
            w.write(",\n");
            writeClip(w, "mc_rifle_ads", "MC Автомат прицел ADS", CharacterProfile.PLAYER_STALKER,
                    0.0, 2.20, false, false, true, "ads", false, false, 90, 120, false);
            w.write(",\n");
            writeClip(w, "mc_rifle_sprint", "MC Автомат такт. бег", CharacterProfile.PLAYER_STALKER,
                    0.0, 5.61, true, false, true, "low_ready", false, false, 90, 120, false);
            w.write(",\n");
            writeClip(w, "mc_heavy_sprint", "MC Булат бег (→ 2.75)", CharacterProfile.PLAYER_HEAVY,
                    0.0, 5.20, true, false, false, null, false, false, 90, 120, true);
            w.write(",\n");
            writeLadderClip(w, "mc_ladder_up", "MC Лестница подъём", CharacterProfile.PLAYER_STALKER,
                    1.05, false, false, 2.0, 0, false);
            w.write(",\n");
            writeLadderClip(w, "mc_ladder_slide", "MC Лестница спуск (скольж.)", CharacterProfile.PLAYER_STALKER,
                    -3.4, null, false, -4.0, 0, false);
            w.write(",\n");
            writeLadderClip(w, "mc_ladder_hold", "MC Лестница осмотр ±78°", CharacterProfile.PLAYER_STALKER,
                    0.0, false, true, 0.0, 180, false);
            w.write(",\n");
            writeLadderClip(w, "mc_ladder_heavy", "MC Булат лестница", CharacterProfile.PLAYER_HEAVY,
                    0.90, false, false, 2.0, 0, true);
            w.write("\n  ]\n}\n");
        }
        System.out.println("AnimStudioJavaBridge: exported 16 real 60 Hz Java clips to " + outPath.toAbsolutePath());
    }

    private static void writeClip(BufferedWriter w, String id, String label, CharacterProfile profile,
                                  double vx, double vz, boolean sprinting, boolean crouching, boolean strafeMode,
                                  String postureClip, boolean watchInspect, boolean doJump,
                                  int warmupTicks, int recordTicks, boolean suggestBulat) throws IOException {
        CharacterAnimEngine eng = new CharacterAnimEngine(profile, 77, Vec3d.ZERO, 0.0, 60);
        if (postureClip != null) {
            eng.setPostureClip(postureClip);
        }
        if (watchInspect) {
            eng.setWatchInspectWeight(1.0);
        }

        double x = 0.0, y = 0.0, z = 0.0, vy = 0.0;
        boolean grounded = true;
        boolean matchCycleLoop = !doJump && Math.hypot(vx, vz) > 0.2;
        boolean matchBreathLoop = !doJump && !matchCycleLoop;
        int extraTailFrames = 8;
        int stopAtFrame = -1;
        int maxTicks = warmupTicks + (matchCycleLoop ? 460 : matchBreathLoop ? 280 : recordTicks);
        double startPhase = -1.0;
        int cyclesCompleted = 0;
        int targetCycles = 2;
        double prevPhase = 0.0;
        double loopLen = 0.0;
        if (matchBreathLoop) {
            loopLen = (1.0 / Math.max(0.05, profile.breathRate())) * 60.0;
            stopAtFrame = (int) Math.ceil(loopLen) + extraTailFrames;
        }

        List<String> encodedFrames = new ArrayList<>(270);
        StringBuilder fb = new StringBuilder(1400);

        for (int t = 0; t < maxTicks; t++) {
            double landingSpeed = 0.0;
            if (doJump && t == warmupTicks + 18) {
                grounded = false;
                vy = 8.4; // Authentic Minecraft jump initial velocity (~1.25 block height)
            }
            if (!grounded) {
                vy -= 26.0 * DT;
                y += vy * DT;
                if (y <= 0.0) {
                    y = 0.0;
                    landingSpeed = vy;
                    vy = 0.0;
                    grounded = true;
                }
            }
            x += vx * DT;
            z += vz * DT;

            Input in = new Input(new Vec3d(x, y, z), new Vec3d(vx, vy, vz), 0.0, 0.0,
                    grounded, landingSpeed, sprinting, crouching, false, strafeMode);
            eng.stepFixed(in, SurfaceSampler.FLAT, DT);

            if (t >= warmupTicks) {
                int frameIdx = encodedFrames.size();
                double curPhase = eng.locomotion.gaitPhase;
                boolean stopAfterThisFrame = false;
                if (matchCycleLoop && stopAtFrame < 0) {
                    if (startPhase < 0.0) {
                        startPhase = curPhase;
                        prevPhase = curPhase;
                        double simSpd = Math.max(0.2, eng.locomotion.speed);
                        double cycleSec = eng.locomotion.telemetry.strideLength / simSpd;
                        double breathPeriod = 1.0 / Math.max(0.05, profile.breathRate());
                        targetCycles = Math.max(2, (int) Math.round(breathPeriod / Math.max(0.15, cycleSec)));
                    } else {
                        double dPrev = ((prevPhase - startPhase) + 1.0) % 1.0;
                        double dCur = ((curPhase - startPhase) + 1.0) % 1.0;
                        if (dCur < dPrev && frameIdx > 10) {
                            cyclesCompleted++;
                            if (cyclesCompleted >= targetCycles) {
                                double remainBefore = 1.0 - dPrev;
                                double totalStep = remainBefore + dCur;
                                double frac = totalStep > 1.0e-6 ? remainBefore / totalStep : 0.0;
                                loopLen = (frameIdx - 1) + frac;
                                stopAtFrame = frameIdx + extraTailFrames;
                            }
                        }
                        prevPhase = curPhase;
                    }
                }
                if (stopAtFrame >= 0 && frameIdx >= stopAtFrame) {
                    stopAfterThisFrame = true;
                }

                // Sample exact canonical local SkeletonPose (identical for 3P and 1P Bodycam!)
                // so the studio runs the exact same joint-space Quat.slerp + FK pipeline as Minecraft & Polygon.
                CharacterAnimEngine.RenderState rs = eng.sampleRenderState(1.0);
                HumanoidSkeleton.SkeletonPose pose = rs.pose();
                Vec3d pelvisOff = pose.posOffset[HumanoidSkeleton.PELVIS];
                double[] localRot = flattenLocalRot(pose);
                HumanoidLocomotion.Telemetry tel = rs.telemetry();
                double bodyYaw = eng.locomotion.bodyYaw;
                Vec3d lf = eng.locomotion.leftFoot.currentPos.sub(rs.rootOrigin());
                Vec3d rf = eng.locomotion.rightFoot.currentPos.sub(rs.rootOrigin());
                double lLift = eng.locomotion.leftFoot.liftHeight;
                double rLift = eng.locomotion.rightFoot.liftHeight;
                boolean hasRifle = rs.hasRifle();
                boolean rifleSlung = rs.rifleSlung();
                double tacW = rs.tacSprintWeight();
                double watchW = rs.watchWeight();

                double fpmBaseBack = AnimMath.lerp(0.25, 0.27, tel.crouchBlend);
                double fpmTotalBack = fpmBaseBack + CharacterAnimEngine.firstPersonExtraBack(tel.sprintBlend, tel.crouchBlend);
                double eyeY = AnimMath.lerp(1.62, 1.27, tel.crouchBlend);

                fb.setLength(0);
                fb.append("        {");
                fb.append("\"by\":").append(f(bodyYaw));
                fb.append(",\"ey\":").append(f(eyeY));
                fb.append(",\"fb\":").append(f(fpmTotalBack));
                fb.append(",\"ry\":").append(f(y));
                fb.append(",\"hr\":").append(hasRifle ? "1" : "0");
                fb.append(",\"rs\":").append(rifleSlung ? "1" : "0");
                fb.append(",\"tsw\":").append(f(tacW));
                fb.append(",\"ww\":").append(f(watchW));
                fb.append(",\"tel\":{");
                fb.append("\"spd\":").append(f(tel.speed));
                fb.append(",\"str\":").append(f(tel.strideLength));
                fb.append(",\"cad\":").append(f(tel.cadenceSpm));
                fb.append(",\"lp\":").append(tel.leftPlanted ? "1" : "0");
                fb.append(",\"rp\":").append(tel.rightPlanted ? "1" : "0");
                fb.append(",\"lsm\":").append(f(tel.leftSlideMm));
                fb.append(",\"rsm\":").append(f(tel.rightSlideMm));
                fb.append(",\"lk\":").append(f(tel.leftKneeDeg));
                fb.append(",\"rk\":").append(f(tel.rightKneeDeg));
                fb.append(",\"py\":").append(f(tel.pelvisHeight - y));
                fb.append(",\"cb\":").append(f(tel.crouchBlend));
                fb.append(",\"sb\":").append(f(tel.sprintBlend));
                fb.append(",\"fp\":").append(tel.flightPhase ? "1" : "0");
                fb.append(",\"ds\":").append(tel.doubleSupport ? "1" : "0");
                fb.append(",\"g\":").append(tel.grounded ? "1" : "0");
                fb.append(",\"ld\":").append(f(tel.landingDip));
                fb.append(",\"lf\":[").append(f(lf.x())).append(',').append(f(lf.y())).append(',').append(f(lf.z())).append(',').append(f(lLift)).append(']');
                fb.append(",\"rf\":[").append(f(rf.x())).append(',').append(f(rf.y())).append(',').append(f(rf.z())).append(',').append(f(rLift)).append(']');
                fb.append("}");
                fb.append(",\"po\":[").append(f(pelvisOff.x())).append(',').append(f(pelvisOff.y())).append(',').append(f(pelvisOff.z())).append(']');
                fb.append(",\"q\":["); appendArr(fb, localRot); fb.append("]}");
                encodedFrames.add(fb.toString());

                if (stopAfterThisFrame) {
                    break;
                }
            }
        }

        w.write("    {\n");
        w.write("      \"id\": \"" + id + "\",\n");
        w.write("      \"label\": \"" + label + "\",\n");
        w.write("      \"profile\": \"" + profile.id() + "\",\n");
        w.write("      \"suggestArmor\": " + (suggestBulat ? "\"bulat\"" : "\"none\"") + ",\n");
        w.write("      \"vel\": [" + f(vx) + "," + f(vz) + "],\n");
        w.write("      \"loopLen\": " + f(loopLen) + ",\n");
        w.write("      \"frames\": [\n");
        for (int i = 0; i < encodedFrames.size(); i++) {
            if (i > 0) w.write(",\n");
            w.write(encodedFrames.get(i));
        }
        w.write("\n      ]\n    }");
    }

    private static void writeLadderClip(BufferedWriter w, String id, String label, CharacterProfile profile,
                                        double ladderVelY, Boolean slidePreference, boolean scanHeadCone,
                                        double targetDeltaY, int fixedLoopFrames, boolean suggestBulat) throws IOException {
        CharacterAnimEngine eng = new CharacterAnimEngine(profile, 7, Vec3d.ZERO, 0.0, 60);
        eng.setPostureClip("low_ready");
        eng.climbBlend.reset(1.0);

        int warmupTicks = 90;
        int extraTailFrames = 8;
        int maxRecordFrames = fixedLoopFrames > 0 ? fixedLoopFrames + extraTailFrames + 2 : 340;
        double startClimbY = 0.0;
        double prevClimbY = 0.0;
        double loopLen = fixedLoopFrames > 0 ? fixedLoopFrames : 0.0;
        int stopAtFrame = fixedLoopFrames > 0 ? fixedLoopFrames + extraTailFrames : -1;

        List<String> encodedFrames = new ArrayList<>(220);
        StringBuilder fb = new StringBuilder(1600);

        for (int t = 0; t < warmupTicks + maxRecordFrames; t++) {
            double lookYawDeg = 0.0;
            double lookPitchDeg = ladderVelY < -0.5 ? 28.0 : 6.0;
            if (scanHeadCone && t >= warmupTicks) {
                int rf = t - warmupTicks;
                double u = (double) rf / Math.max(1, fixedLoopFrames);
                lookYawDeg = Math.sin(u * AnimMath.TAU) * 76.0;
                lookPitchDeg = 2.0;
            }
            Input in = Input.standing(Vec3d.ZERO, 0.0);
            LadderClimbSolver.LadderInput lin = LadderClimbSolver.LadderInput.studio(
                    ladderVelY, slidePreference, lookYawDeg * AnimMath.DEG2RAD, lookPitchDeg * AnimMath.DEG2RAD);
            eng.stepFixed(in, SurfaceSampler.FLAT, DT, lin);

            if (t >= warmupTicks) {
                int frameIdx = encodedFrames.size();
                double curClimbY = eng.ladder.climbY;
                if (frameIdx == 0) {
                    startClimbY = curClimbY;
                    prevClimbY = curClimbY;
                } else if (Math.abs(targetDeltaY) > 0.1 && stopAtFrame < 0) {
                    double prevDelta = prevClimbY - startClimbY;
                    double curDelta = curClimbY - startClimbY;
                    boolean crossed = targetDeltaY > 0.0
                            ? (prevDelta < targetDeltaY && curDelta >= targetDeltaY)
                            : (prevDelta > targetDeltaY && curDelta <= targetDeltaY);
                    if (crossed && frameIdx > 8) {
                        double denom = curDelta - prevDelta;
                        double frac = Math.abs(denom) > 1.0e-6 ? (targetDeltaY - prevDelta) / denom : 0.0;
                        loopLen = (frameIdx - 1) + AnimMath.clamp(frac, 0.0, 1.0);
                        stopAtFrame = frameIdx + extraTailFrames;
                    }
                    prevClimbY = curClimbY;
                }

                CharacterAnimEngine.RenderState rs = eng.sampleRenderState(1.0);
                HumanoidSkeleton.SkeletonPose pose = rs.pose();
                Vec3d pelvisOff = pose.posOffset[HumanoidSkeleton.PELVIS];
                double[] localRot = flattenLocalRot(pose);
                LadderClimbSolver.LadderTelemetry lt = eng.ladder.telemetry;
                Vec3d lf = eng.ladder.leftFoot.worldPos;
                Vec3d rf = eng.ladder.rightFoot.worldPos;
                Vec3d lh = eng.ladder.leftHand.worldPos;
                Vec3d rh = eng.ladder.rightHand.worldPos;
                double spd = Math.abs(eng.ladder.verticalVel);
                boolean isSlide = rs.ladderMode() == LadderClimbSolver.LadderMode.SLIDE;
                double cad = isSlide ? 0.0 : (spd / LadderClimbSolver.CYCLE_HEIGHT) * 120.0;

                fb.setLength(0);
                fb.append("        {");
                fb.append("\"by\":0");
                fb.append(",\"ey\":1.62");
                fb.append(",\"fb\":0.38");
                fb.append(",\"ry\":0");
                fb.append(",\"hr\":").append(rs.hasRifle() ? "1" : "0");
                fb.append(",\"rs\":").append(rs.rifleSlung() ? "1" : "0");
                fb.append(",\"tsw\":0,\"ww\":0");
                fb.append(",\"sy\":").append(f(rs.ladderScrollY()));
                fb.append(",\"hy\":").append(f(eng.ladder.headYawSpring.value * AnimMath.RAD2DEG));
                fb.append(",\"hp\":").append(f(eng.ladder.headPitchSpring.value * AnimMath.RAD2DEG));
                fb.append(",\"lm\":\"").append(rs.ladderMode().name().toLowerCase(Locale.ROOT)).append('"');
                fb.append(",\"cr\":").append(f(rs.ladderCamRoll()));
                fb.append(",\"cp\":").append(f(rs.ladderCamPitch()));
                fb.append(",\"lh\":[").append(f(lh.x())).append(',').append(f(lh.y())).append(',').append(f(lh.z())).append(',').append(lt.leftHandLocked ? "1" : "0").append(']');
                fb.append(",\"rh\":[").append(f(rh.x())).append(',').append(f(rh.y())).append(',').append(f(rh.z())).append(',').append(lt.rightHandLocked ? "1" : "0").append(']');
                fb.append(",\"tel\":{");
                fb.append("\"spd\":").append(f(spd));
                fb.append(",\"str\":").append(f(LadderClimbSolver.CYCLE_HEIGHT));
                fb.append(",\"cad\":").append(f(cad));
                fb.append(",\"lp\":").append(lt.leftFootLocked ? "1" : "0");
                fb.append(",\"rp\":").append(lt.rightFootLocked ? "1" : "0");
                fb.append(",\"lsm\":").append(f(lt.maxGripSlideMm));
                fb.append(",\"rsm\":").append(f(lt.maxGripSlideMm));
                fb.append(",\"lk\":").append(f(lt.leftKneeDeg));
                fb.append(",\"rk\":").append(f(lt.rightKneeDeg));
                fb.append(",\"le\":").append(f(lt.leftElbowDeg));
                fb.append(",\"re\":").append(f(lt.rightElbowDeg));
                fb.append(",\"py\":").append(f(lt.pelvisY));
                fb.append(",\"cb\":0,\"sb\":0");
                fb.append(",\"fp\":").append(isSlide ? "1" : "0");
                fb.append(",\"ds\":").append((lt.leftHandLocked && lt.rightHandLocked) ? "1" : "0");
                fb.append(",\"g\":1,\"ld\":0");
                fb.append(",\"lf\":[").append(f(lf.x())).append(',').append(f(lf.y())).append(',').append(f(lf.z())).append(',').append(lt.leftFootLocked ? "0" : "0.08").append(']');
                fb.append(",\"rf\":[").append(f(rf.x())).append(',').append(f(rf.y())).append(',').append(f(rf.z())).append(',').append(lt.rightFootLocked ? "0" : "0.08").append(']');
                fb.append("}");
                fb.append(",\"po\":[").append(f(pelvisOff.x())).append(',').append(f(pelvisOff.y())).append(',').append(f(pelvisOff.z())).append(']');
                fb.append(",\"q\":["); appendArr(fb, localRot); fb.append("]}");
                encodedFrames.add(fb.toString());

                if (stopAtFrame >= 0 && frameIdx >= stopAtFrame) {
                    break;
                }
            }
        }

        w.write("    {\n");
        w.write("      \"id\": \"" + id + "\",\n");
        w.write("      \"label\": \"" + label + "\",\n");
        w.write("      \"profile\": \"" + profile.id() + "\",\n");
        w.write("      \"suggestArmor\": " + (suggestBulat ? "\"bulat\"" : "\"none\"") + ",\n");
        w.write("      \"ladder\": true,\n");
        w.write("      \"ladderDeltaY\": " + f(targetDeltaY) + ",\n");
        w.write("      \"vel\": [0,0],\n");
        w.write("      \"loopLen\": " + f(loopLen) + ",\n");
        w.write("      \"frames\": [\n");
        for (int i = 0; i < encodedFrames.size(); i++) {
            if (i > 0) w.write(",\n");
            w.write(encodedFrames.get(i));
        }
        w.write("\n      ]\n    }");
    }

    private static double[] flattenLocalRot(HumanoidSkeleton.SkeletonPose pose) {
        double[] out = new double[HumanoidSkeleton.BONE_COUNT * 4];
        for (int i = 0; i < HumanoidSkeleton.BONE_COUNT; i++) {
            Quatd q = pose.rot[i];
            out[i * 4] = q.x();
            out[i * 4 + 1] = q.y();
            out[i * 4 + 2] = q.z();
            out[i * 4 + 3] = q.w();
        }
        return out;
    }

    private static void appendArr(StringBuilder sb, double[] arr) {
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(f(arr[i]));
        }
    }

    private static String f(double v) {
        if (Math.abs(v) < 1.0e-6) {
            return "0";
        }
        return String.format(Locale.ROOT, "%.5f", v);
    }
}
