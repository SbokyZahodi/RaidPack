package com.example.examplemod.hideout.client.compat;

import com.example.examplemod.hideout.client.WorkshopLayout;
import com.google.gson.GsonBuilder;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO;
import com.tacz.guns.client.resource.pojo.model.BonesItem;
import com.tacz.guns.client.resource.pojo.model.CubesItem;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Exercises perspective framing and interrupted camera moves without loading the game renderer. */
public final class WorkshopGunViewTest {
    private WorkshopGunViewTest() { }

    public static void verify() throws IOException {
        verifyUnnamedGeometry();
        verifyHamrFraming();
        verifyOverviewScale();
        var rifle = new WorkshopGunCamera.Bounds(new Vector3f(-.2F, .65F, -1.65F), new Vector3f(.2F, 1.55F, .7F));
        var pistol = new WorkshopGunCamera.Bounds(new Vector3f(-.1F, 1.08F, -.53F), new Vector3f(.1F, 1.63F, .36F));
        var side = new Quaternionf().rotationZ((float) Math.PI).rotateY(-1.38F);
        for (boolean stats : new boolean[]{false, true}) {
            var viewport = WorkshopGunLayout.viewport(stats, false);
            float overviewAspect = viewport.width() / (float) viewport.height();
            assertFramed(rifle, WorkshopGunCamera.overview(rifle, side, overviewAspect), overviewAspect, .87F);
            assertFramed(pistol, WorkshopGunCamera.overview(pistol, side, overviewAspect), overviewAspect, .87F);

            var focusedViewport = WorkshopGunLayout.viewport(stats, true);
            float aspect = focusedViewport.width() / (float) focusedViewport.height();
            verifyMagazineFocus(rifle, side, aspect, new Vector3f(0, .83F, -.2F), 35);
            verifyMagazineFocus(pistol, side, aspect, new Vector3f(0, -1.2F, .12F), 22.5F);
            require(focusedViewport.y() + focusedViewport.height() < WorkshopGunLayout.TRAY.y(),
                    "the focused weapon must stay above the tray");
            require(viewport.height() > focusedViewport.height(), "the overview must use the open area below the weapon");
            require(!stats || focusedViewport.x() > WorkshopGunLayout.STATS.x() + WorkshopGunLayout.STATS.width(),
                    "properties must have their own space alongside the model");
        }
        for (int i = 0; i < WorkshopGunLayout.PARTS_PER_PAGE; i++) {
            var part = WorkshopGunLayout.part(i);
            require(WorkshopGunLayout.TRAY.contains(part.x(), part.y())
                    && WorkshopGunLayout.TRAY.contains(part.x() + part.width() - 1, part.y() + part.height() - 1),
                    "each catalog choice must fit the tray");
            require(part.x() + part.width() <= 1158, "catalog entries must leave space for pagination");
        }
        for (int count = 1; count <= 6; count++) {
            for (int i = 0; i < count; i++) {
                WorkshopLayout.Rect slot = WorkshopGunLayout.slot(i, count);
                var rail = WorkshopGunLayout.rail(count);
                require(rail.contains(slot.x(), slot.y()) && rail.contains(slot.x() + slot.width() - 1, slot.y() + slot.height() - 1)
                                && slot.y() + slot.height() <= WorkshopGunLayout.viewport(false, true).y(),
                        "slot buttons must fit the rail above the focused weapon");
                if (i > 0) require(slot.x() > WorkshopGunLayout.slot(i - 1, count).x() + slot.width(), "slot hit areas overlap");
            }
        }

        var overview = WorkshopGunCamera.overview(rifle, side, 3.3F);
        var scope = WorkshopGunCamera.closeUp(rifle, overview, new Vector3f(0, .65F, -.2F), side, .8F, 3.3F);
        var muzzle = WorkshopGunCamera.closeUp(rifle, overview, new Vector3f(0, .95F, -1.6F),
                new Quaternionf(side).rotateY(-.5F), Float.NaN, 3.3F);
        require(scope.distance() < overview.distance(), "a scope view should magnify the weapon when its silhouette fits");
        assertFramed(rifle, scope, 3.3F, .95F);
        assertFramed(rifle, muzzle, 3.3F, .95F);
        var camera = new WorkshopGunCamera();
        camera.aim(overview, 0);
        camera.aim(scope, 10_000_000L);
        long switchAt = 130_000_000L;
        var moving = camera.view(switchAt);
        require(moving.distance() < overview.distance() && moving.distance() > scope.distance(), "camera should interpolate zoom");
        camera.aim(muzzle, switchAt);
        var redirected = camera.view(switchAt);
        require(redirected.focus().distance(moving.focus()) < 1e-5F
                && Math.abs(redirected.rotation().dot(moving.rotation())) > .9999F
                && redirected.distance() == moving.distance(), "switching slots mid-move must preserve the current frame");
        require(camera.view(switchAt + 500_000_000L).equals(muzzle), "camera must settle on the most recent slot");
        camera.reset();
        camera.aim(overview, switchAt);
        require(camera.view(switchAt).focus().equals(overview.focus()), "a different gun starts with its own overview");
    }

    private static void verifyOverviewScale() {
        // MP5A5 with HAMR: captured FIXED bounds, expressed in the model's Z-long basis.
        var mp5 = new WorkshopGunCamera.Bounds(new Vector3f(-.3038F, .835F, -1.1119F),
                new Vector3f(.1644F, 2.0145F, .7813F));
        var angle = new Quaternionf().rotationX((float) Math.toRadians(9)).rotateY((float) Math.toRadians(-12))
                .rotateZ((float) Math.PI).rotateY((float) Math.toRadians(-89.9));
        for (boolean stats : new boolean[]{false, true}) {
            var pane = WorkshopGunLayout.viewport(stats, false);
            float aspect = pane.width() / (float) pane.height();
            var view = WorkshopGunCamera.overview(mp5, angle, aspect);
            assertFramed(mp5, view, aspect, .87F);

            Vector3f front = mp5.center();
            Vector3f rear = new Vector3f(front);
            front.z = mp5.min().z;
            rear.z = mp5.max().z;
            float width = Math.abs(project(view, aspect, front).x - project(view, aspect, rear).x) * .5F;
            require(width * pane.width() > WorkshopLayout.WIDTH * .37F,
                    "the MP5A5 must fill a substantial part of the workshop width with or without properties");
        }
    }

    private static void verifyUnnamedGeometry() {
        var receiver = new BedrockPart("receiver");
        receiver.setPos(0, 16, 0);
        var rotatedCube = new BedrockPart(null);
        rotatedCube.setPos(16, 0, -16);
        rotatedCube.setInitRotationAngle(0, (float) Math.PI / 2, 0);
        rotatedCube.cubes.add((pose, vertices, light, overlay, r, g, b, a) -> {
            vertices.vertex(pose.pose(), 0, 0, 0).endVertex();
            vertices.vertex(pose.pose(), 0, .5F, 2).endVertex();
        });
        receiver.addChild(rotatedCube);

        var bounds = WorkshopGunPreview.measure(List.of(receiver));
        require(bounds != null && bounds.min().distance(new Vector3f(1, 1, -1)) < 1e-5F
                && bounds.max().distance(new Vector3f(3, 1.5F, -1)) < 1e-5F,
                "unnamed TaCZ geometry must contribute its transformed vertices to the preview bounds");
    }

    private static void verifyHamrFraming() throws IOException {
        var gun = readTaCZModel("gun/m4a1_geo.json").getGeometryModelNew().getBones();
        var optic = readTaCZModel("attachment/scope_hamr_geo.json").getGeometryModelNew().getBones();
        var body = WorkshopGunPreview.measure(boundsFixture(gun));
        var pivot = gun.stream().filter(bone -> "scope_pos".equals(bone.getName())).findFirst().orElseThrow().getPivot();
        var mount = new BedrockPart("scope_pos");
        mount.setPos(pivot.get(0), 24 - pivot.get(1), pivot.get(2));
        require(body != null, "the bundled M4A1 must expose its mesh");

        var opticParts = boundsFixture(optic);
        var housing = WorkshopGunPreview.measure(opticParts);
        require(housing != null && housing.span() > .8F && housing.span() < 1.2F,
                "the physical HAMR housing must retain its authored size");
        var combined = WorkshopGunPreview.measureMountedAttachment(body, mount, opticParts);
        require(combined.span() <= body.span() * 1.1F, "HAMR reticles must not inflate the M4A1 silhouette");

        var viewport = WorkshopGunLayout.viewport(true, true);
        float aspect = viewport.width() / (float) viewport.height();
        var side = new Quaternionf().rotationZ((float) Math.PI).rotateY(-1.57F);
        var overview = WorkshopGunCamera.overview(combined, side, aspect);
        var opticTilt = new Quaternionf(side).rotateY(.65F);
        var focused = WorkshopGunCamera.closeUp(combined, overview, combined.center(), opticTilt, .5F, aspect);
        assertFramed(combined, focused, aspect, .95F);
        Vector3f left = body.center();
        Vector3f right = new Vector3f(left);
        left.z = body.min().z;
        right.z = body.max().z;
        require(Math.abs(project(focused, aspect, left).x - project(focused, aspect, right).x) > .45F,
                "with properties open, M4A1 must fill a useful part of the focused viewport");
    }

    // Use the authored hierarchy and cube envelopes without TaCZ's SRG-bound renderer.
    // UVs and cube rotations are immaterial to the large reticle bounds regression.
    private static List<BedrockPart> boundsFixture(List<BonesItem> bones) {
        var parts = new HashMap<String, BedrockPart>();
        for (var bone : bones) parts.put(bone.getName(), new BedrockPart(bone.getName()));
        var roots = new ArrayList<BedrockPart>();
        for (var bone : bones) {
            var part = parts.get(bone.getName());
            var parent = parts.get(bone.getParent());
            if (parent == null) roots.add(part);
            else parent.addChild(part);

            if (bone.getCubes() == null) continue;
            for (var cube : bone.getCubes()) {
                var origin = cube.getOrigin();
                var size = cube.getSize();
                float x = origin.get(0), y = origin.get(1), z = origin.get(2);
                float dx = size.get(0), dy = size.get(1), dz = size.get(2);
                part.cubes.add((pose, vertices, light, overlay, r, g, b, a) -> {
                    vertices.vertex(pose.pose(), x / 16, (24 - y) / 16, z / 16).endVertex();
                    vertices.vertex(pose.pose(), (x + dx) / 16, (24 - y - dy) / 16, (z + dz) / 16).endVertex();
                });
            }
        }
        return roots;
    }

    private static BedrockModelPOJO readTaCZModel(String relative) throws IOException {
        String resource = "/assets/tacz/custom/tacz_default_gun/assets/tacz/geo_models/" + relative;
        try (var data = BedrockGunModel.class.getResourceAsStream(resource)) {
            if (data == null) throw new IOException("Missing bundled TaCZ geometry " + resource);
            return new GsonBuilder().registerTypeAdapter(CubesItem.class, new CubesItem.Deserializer()).create()
                    .fromJson(new InputStreamReader(data, StandardCharsets.UTF_8), BedrockModelPOJO.class);
        }
    }

    private static void verifyMagazineFocus(WorkshopGunCamera.Bounds bounds, Quaternionf angle, float aspect,
                                            Vector3f mount, float roll) {
        var overview = WorkshopGunCamera.overview(bounds, angle, aspect);
        var magazineAngle = new Quaternionf().rotationZ((float) Math.toRadians(roll)).mul(angle);
        var magazine = WorkshopGunCamera.closeUp(bounds, overview, mount, magazineAngle, .1F, aspect);
        require(Math.abs(magazine.focus().y - bounds.center().y()) <= (bounds.max().y - bounds.min().y()) * .12F,
                "a magazine pivot outside the visible mesh cannot pull the camera away from the weapon");
        require(Math.abs(magazine.rotation().dot(magazineAngle)) > .9999F,
                "the authored magazine angle is retained");
        assertFramed(bounds, magazine, aspect, .95F);

        var camera = new WorkshopGunCamera();
        camera.aim(overview, 0);
        camera.aim(magazine, 10_000_000L);
        for (int frame = 0; frame <= 18; frame++) {
            var moving = camera.view(10_000_000L + frame * 16_000_000L);
            assertFramed(bounds, WorkshopGunCamera.keepInFrame(bounds, moving, aspect), aspect, .95F);
        }
    }

    private static void assertFramed(WorkshopGunCamera.Bounds bounds, WorkshopGunCamera.View view,
                                     float aspect, float limit) {
        for (int i = 0; i < 8; i++) {
            Vector3f point = new Vector3f((i & 1) == 0 ? bounds.min().x : bounds.max().x,
                    (i & 2) == 0 ? bounds.min().y : bounds.max().y,
                    (i & 4) == 0 ? bounds.min().z : bounds.max().z);
            Vector3f projected = project(view, aspect, point);
            require(projected.isFinite() && Math.abs(projected.x) <= limit && Math.abs(projected.y) <= limit
                    && Math.abs(projected.z) < 1F, "the rotated gun must fit the camera frustum");
        }
    }

    private static Vector3f project(WorkshopGunCamera.View view, float aspect, Vector3f point) {
        return new Matrix4f().setPerspective(WorkshopGunCamera.FOV, aspect, .008F, 24F)
                .translate(0, 0, -view.distance()).rotate(view.rotation()).translate(new Vector3f(view.focus()).negate())
                .transformProject(point, new Vector3f());
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
