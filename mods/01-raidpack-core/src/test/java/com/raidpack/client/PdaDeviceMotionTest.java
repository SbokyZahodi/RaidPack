package com.raidpack.client;

/** Offline choreography and interruption checks; no Minecraft bootstrap. */
public final class PdaDeviceMotionTest {
    public static void main(String[] args) {
        for (int cycle = 0; cycle < 4; cycle++) {
            PdaDeviceMotion motion = new PdaDeviceMotion();
            motion.open(true);
            require(!motion.deviceVisible(), "held item must leave before the device appears");
            for (int i = 0; i < PdaDeviceMotion.LOWER_TICKS; i++) motion.tick();
            require(motion.phase() == PdaDeviceMotion.Phase.DRAW, "lower to draw");
            for (int i = 0; i < PdaDeviceMotion.DRAW_TICKS; i++) motion.tick();
            require(motion.ready(), "draw to hold");
            var frozen = motion.sample(.4F);
            for (int i = 0; i < 200; i++) require(frozen.equals(motion.sample(.4F)), "render count must not advance time");
            motion.close(.4F);
            for (int i = 0; i <= PdaDeviceMotion.STOW_TICKS; i++) motion.tick();
            require(!motion.deviceVisible(), "screen detaches only after stow");
            require(motion.phase() == PdaDeviceMotion.Phase.RETURN, "restore held item after PDA leaves");
            for (int i = 0; i < PdaDeviceMotion.RETURN_TICKS; i++) motion.tick();
            require(!motion.active(), "full cycle releases both hands");
        }
        // Close from every part of the draw, including between fixed ticks.
        for (int tick = 0; tick < PdaDeviceMotion.DRAW_TICKS + 30; tick++) {
            PdaDeviceMotion motion = new PdaDeviceMotion();
            motion.show();
            for (int i = 0; i < tick; i++) motion.tick();
            float partial = .37F;
            var a = motion.sample(partial);
            var beforeVelocity = motion.sample(partial + .005F).add(a.multiply(-1)).multiply(200);
            motion.close(partial);
            close(motion.sample(partial), a, .0001F, "close preserves current pose");
            var afterVelocity = motion.sample(partial + .005F).add(a.multiply(-1)).multiply(200);
            close(afterVelocity, beforeVelocity, .09F, "close preserves velocity");
            for (int i = 0; i < PdaDeviceMotion.STOW_TICKS; i++) {
                var p = motion.sample(.5F);
                require(Float.isFinite(p.x() + p.y() + p.z() + p.pitch() + p.yaw() + p.roll()), "finite exit pose");
                motion.tick();
            }
        }
        PdaDeviceMotion draw = new PdaDeviceMotion();
        draw.show();
        // No velocity discontinuity at the authored intermediate keys.
        for (int tick = 0; tick < PdaDeviceMotion.DRAW_TICKS; tick++) {
            var key = draw.sample(0);
            if (tick > 0) {
                var left = key.add(draw.sample(-.002F).multiply(-1)).multiply(500);
                var right = draw.sample(.002F).add(key.multiply(-1)).multiply(500);
                close(left, right, .04F, "draw tangent continuity");
            }
            draw.tick();
        }
        float restingPitch = draw.sample(0).pitch();
        for (int i = 0; i < 2000; i++) {
            var p = draw.sample(.7F);
            require(Math.abs(p.x()) < .002F && Math.abs(p.y()) < .003F, "holding stays readable");
            require(Math.abs(p.pitch() - restingPitch) < .2F, "breathing is restrained");
            draw.tick();
        }
        PdaDeviceMotion cancel = new PdaDeviceMotion();
        cancel.open(true); cancel.tick(); cancel.tick();
        float lower = cancel.lower(0);
        cancel.open(true);
        require(cancel.phase() == PdaDeviceMotion.Phase.RETURN, "second P aborts lowering");
        near(cancel.lower(0), lower, .001F, "abort equip position");
        cancel.tick();
        lower = cancel.lower(0);
        cancel.open(true);
        near(cancel.lower(0), lower, .001F, "reopen equip position");
        cancel.reset();
        require(!cancel.active(), "death/world reset releases scene");
        cantAndPowerOn();
        sideStowAndPowerOff();
        walking();
        System.out.println("PDA motion: phases, render independence, canted draw, sideways stow, power-on/off markers and screen boot/shutdown, contacts/exit continuity, bounded idle and travel-driven walking/stop/crouch verified");
    }

    private static void cantAndPowerOn() {
        PdaDeviceMotion motion = new PdaDeviceMotion();
        motion.open(true);
        for (int i = 0; i < PdaDeviceMotion.LOWER_TICKS; i++) {
            motion.tick();
            require(!motion.consumePowerOnEvent(), "lowering held item never powers PDA");
            require(motion.screenPower(.5F) == 0, "screen stays off while lowering held item");
        }
        require(motion.phase() == PdaDeviceMotion.Phase.DRAW, "lower transitions to draw");
        int events = 0;
        float previousPower = 0;
        for (int tick = 0; tick < PdaDeviceMotion.DRAW_TICKS; tick++) {
            var pose = motion.sample(0);
            if (tick >= 3 && tick <= 9) {
                require(pose.roll() < -4.5F && pose.pitch() < -4.5F && pose.yaw() > 3.0F,
                        "visible lift keeps a readable cant at tick " + tick + ": " + pose);
            }
            float beforePower = motion.screenPower(.5F);
            if (tick < PdaDeviceMotion.POWER_ON_TICK) {
                require(beforePower == 0, "screen stays dark before power-on tick " + tick);
            } else {
                require(beforePower >= previousPower && beforePower <= 1, "screen power rises monotonically");
                previousPower = beforePower;
            }
            motion.tick();
            if (motion.consumePowerOnEvent()) {
                events++;
                require(tick == PdaDeviceMotion.POWER_ON_TICK - 1, "power-on fires on crossing POWER_ON_TICK");
                require(!motion.consumePowerOnEvent(), "power-on event is consumed once");
            }
        }
        require(events == 1 && motion.powered(), "exactly one power-on event per draw");
        near(motion.screenPower(.25F), 1, .0001F, "screen reaches full brightness by HOLD");

        // Early cancel before POWER_ON_TICK must never fire power-on or light the display.
        PdaDeviceMotion early = new PdaDeviceMotion();
        early.show();
        for (int i = 0; i < PdaDeviceMotion.POWER_ON_TICK - 1; i++) {
            early.tick();
            require(!early.consumePowerOnEvent(), "no premature power-on");
        }
        early.close(.35F);
        for (int i = 0; i <= PdaDeviceMotion.STOW_TICKS; i++) {
            require(!early.consumePowerOnEvent(), "stowing before power-on never wakes screen");
            require(!early.consumePowerOffEvent(), "stowing an unlit device never plays power-off");
            require(early.screenPower(.5F) == 0, "screen stays unlit during early stow");
            early.tick();
        }

        // Closing mid-boot retains the captured brightness at the close instant, then shuts down.
        PdaDeviceMotion midBoot = new PdaDeviceMotion();
        midBoot.show();
        for (int i = 0; i < PdaDeviceMotion.POWER_ON_TICK + 2; i++) midBoot.tick();
        require(midBoot.consumePowerOnEvent(), "crossed power-on");
        float midPower = midBoot.screenPower(.4F);
        require(midPower > .2F && midPower < .8F, "mid-boot brightness is partial");
        midBoot.close(.4F);
        near(midBoot.screenPower(.4F), midPower, .0001F, "stow retains captured screen brightness");
        int midOffEvents = 0;
        for (int i = 0; i <= PdaDeviceMotion.STOW_TICKS; i++) {
            midBoot.tick();
            if (midBoot.consumePowerOffEvent()) midOffEvents++;
        }
        require(midOffEvents == 1, "closing a partially lit screen fires power-off once");
        midBoot.reset();
        require(!midBoot.powered() && midBoot.screenPower(.5F) == 0, "reset clears power state");
    }

    private static void sideStowAndPowerOff() {
        PdaDeviceMotion motion = held();
        require(motion.powered(), "held device is powered");
        motion.close(0);
        int offEvents = 0;
        float prevPower = 1;
        float maxSideX = 0, maxYaw = 0, minRoll = 0;
        for (int tick = 0; tick < PdaDeviceMotion.STOW_TICKS; tick++) {
            var pose = motion.sample(.5F);
            maxSideX = Math.max(maxSideX, pose.x());
            maxYaw = Math.max(maxYaw, pose.yaw());
            minRoll = Math.min(minRoll, pose.roll());
            float power = motion.screenPower(.5F);
            require(power <= prevPower + .0001F && power >= 0, "screen power drops monotonically during stow");
            prevPower = power;
            if (tick >= PdaDeviceMotion.POWER_OFF_TICK + PdaDeviceMotion.SCREEN_SHUTDOWN_TICKS) {
                near(power, 0, .0001F, "screen finishes shutting down before the device leaves the viewport");
            }
            motion.tick();
            if (motion.consumePowerOffEvent()) {
                offEvents++;
                require(!motion.consumePowerOffEvent(), "power-off event is consumed once");
            }
        }
        require(offEvents == 1 && !motion.powered(), "exactly one power-off event on stowing a lit PDA");
        require(maxSideX > 1.0F && maxYaw > 25 && minRoll < -20,
                "stowing sweeps clearly out to the side: x=" + maxSideX + " yaw=" + maxYaw + " roll=" + minRoll);
    }

    private static void walking() {
        PdaDeviceMotion walking = held(), idle = held(), crouching = held();
        float largestWalk = 0, largestCrouch = 0;
        for (int tick = 0; tick < 120; tick++) {
            walking.tick(.215F, true, false);
            idle.tick();
            crouching.tick(.215F, true, true);
            for (int frame = 0; frame < 12; frame++) {
                float partial = frame / 12F;
                var delta = walking.sample(partial).add(idle.sample(partial).multiply(-1));
                require(Math.abs(delta.x()) <= .00341F && Math.abs(delta.y()) <= .00221F
                        && Math.abs(delta.roll()) <= .421F && Math.abs(delta.pitch()) <= .241F,
                        "step motion must stay small enough to read the screen");
                largestWalk = Math.max(largestWalk, Math.abs(delta.roll()));
                largestCrouch = Math.max(largestCrouch, Math.abs(crouching.sample(partial).roll() - idle.sample(partial).roll()));
                require(walking.sample(partial).equals(walking.sample(partial)), "render does not advance walking");
            }
            var boundary = walking.sample(1);
            walking.tick(0, false, false);
            idle.tick();
            crouching.tick(0, false, false);
            close(boundary, walking.sample(0), .0001F, "step interpolation joins fixed ticks");
        }
        require(largestWalk > .2F && largestCrouch < largestWalk * .51F,
                "real movement gives visible sway; crouching halves its weight");
        for (int tick = 0; tick < 35; tick++) { walking.tick(); idle.tick(); }
        close(walking.sample(.5F), idle.sample(.5F), .0001F, "stopping settles without a persistent step loop");
        for (float distance : new float[]{0, 8, Float.NaN, Float.POSITIVE_INFINITY, -.2F}) {
            PdaDeviceMotion invalid = held(), still = held();
            for (int i = 0; i < 30; i++) { invalid.tick(distance, true, false); still.tick(); }
            close(invalid.sample(.5F), still.sample(.5F), .0001F, "wall/teleport/invalid travel does not start a step");
        }
        PdaDeviceMotion air = held(), still = held();
        for (int i = 0; i < 30; i++) { air.tick(.215F, false, false); still.tick(); }
        close(air.sample(.5F), still.sample(.5F), .0001F, "airborne/passenger movement is not walking");
        for (float partial : new float[]{0, .37F, .99F}) {
            PdaDeviceMotion closing = held();
            for (int i = 0; i < 25; i++) closing.tick(.215F, true, false);
            var pose = closing.sample(partial);
            closing.close(partial);
            close(closing.sample(partial), pose, .0001F, "stowing retains the current walking pose");
            closing.reset();
            closing.show();
            PdaDeviceMotion fresh = new PdaDeviceMotion();
            fresh.show();
            close(closing.sample(.5F), fresh.sample(.5F), .0001F, "world/owner/reopen clears step state");
        }
    }

    private static PdaDeviceMotion held() {
        PdaDeviceMotion motion = new PdaDeviceMotion();
        motion.show();
        for (int i = 0; i < PdaDeviceMotion.DRAW_TICKS; i++) motion.tick();
        return motion;
    }

    private static void close(PdaDeviceMotion.Pose a, PdaDeviceMotion.Pose b, float tolerance, String reason) {
        near(a.x(),b.x(),tolerance,reason); near(a.y(),b.y(),tolerance,reason); near(a.z(),b.z(),tolerance,reason);
        near(a.pitch(),b.pitch(),tolerance,reason); near(a.yaw(),b.yaw(),tolerance,reason); near(a.roll(),b.roll(),tolerance,reason);
    }
    private static void near(float a,float b,float tolerance,String reason) {
        require(Math.abs(a-b) < tolerance, reason + ": " + a + " / " + b);
    }
    private static void require(boolean ok,String reason) { if (!ok) throw new AssertionError(reason); }
}
