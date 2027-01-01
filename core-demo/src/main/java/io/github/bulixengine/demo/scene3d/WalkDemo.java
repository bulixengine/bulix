package io.github.bulixengine.demo.scene3d;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.KeyboardEvent;
import io.github.bulixengine.api.event.MouseEvent;
import io.github.bulixengine.api.scene3d.Panel3D;
import io.github.bulixengine.api.scene3d.Scene;
import io.github.bulixengine.api.scene3d.Viewport3D;
import io.github.bulixengine.api.scene3d.camera.PerspectiveCamera;
import java.util.HashSet;
import java.util.Set;

/**
 * ゲームの入力の見本（BX-213J）: 3D の中に置いた HTML の看板（文字の入力・ボタン・つまみ）と、マウスで見回し WASD で歩く視点。「歩く」を押すと
 * ポインタを捕捉し、Esc で HTML の操作に戻る。
 */
final class WalkDemo {
    private static final double SPEED = 5, TURN = 0.003;

    private final Set<String> held = new HashSet<>();
    private double x = 0, z = 9, yaw, pitch;
    private double last = Double.NaN;

    static void build(Scene scene, Document doc, Viewport3D window) { new WalkDemo(scene, doc, window); }

    private WalkDemo(Scene scene, Document doc, Viewport3D window) {
        Element view = window.getElement();
        Panel3D sign = scene.createPanel();
        sign.setPixelsPerUnit(40);
        sign.setPosition(1.5, 6.4, 0);
        sign.setRotation(0, -0.35, 0);
        Element card = sign.getElement();
        card.setAttribute("class", "sign");
        card.setInnerHTML("<b>看板</b><input id='signName' value='ブロックの村'><label>明るさ <input id='signLight' type='range' min='0' max='100' value='70'></label>"
                + "<button id='signGo'>名前を付ける</button><span id='signSaid'>名前を入れてください</span>");
        scene.add(sign);
        doc.getElementById("signGo").addEventListener("click", e ->
                doc.getElementById("signSaid").setTextContent("ようこそ " + ((io.github.bulixengine.api.form.HTMLInputElement) doc.getElementById("signName")).getValue()));

        PerspectiveCamera orbit = (PerspectiveCamera) window.getCamera();
        PerspectiveCamera eye = scene.createPerspectiveCamera(60, 0.05, 100);
        doc.getElementById("walk").addEventListener("click", e -> view.requestPointerLock());
        doc.addEventListener("pointerlockchange", e -> {
            boolean on = doc.getPointerLockElement() == view;
            held.clear();
            last = Double.NaN;
            window.setCamera(on ? eye : orbit);
            doc.getElementById("walkState").setTextContent(on ? "歩いています（WASD・マウス。Esc で戻る）" : "HTML を操作できます");
            scene.setAnimationLoop(on ? time -> step(eye, time) : null);
        });
        view.addEventListener("mousemove", e -> {
            if (doc.getPointerLockElement() != view) return;
            MouseEvent m = (MouseEvent) e;
            yaw -= m.getMovementX() * TURN;
            pitch = Math.max(-1.5, Math.min(1.5, pitch - m.getMovementY() * TURN));
        });
        doc.addEventListener("keydown", e -> {
            if (doc.getPointerLockElement() == view) held.add(((KeyboardEvent) e).getCode());
        });
        doc.addEventListener("keyup", e -> held.remove(((KeyboardEvent) e).getCode()));
    }

    private void step(PerspectiveCamera eye, double time) {
        double dt = Double.isNaN(last) ? 0 : Math.min(0.1, (time - last) / 1000) * SPEED;
        last = time;
        double ahead = (held.contains("KeyW") ? dt : 0) - (held.contains("KeyS") ? dt : 0);
        double side = (held.contains("KeyD") ? dt : 0) - (held.contains("KeyA") ? dt : 0);
        x += -Math.sin(yaw) * ahead + Math.cos(yaw) * side;
        z += -Math.cos(yaw) * ahead - Math.sin(yaw) * side;
        eye.setPosition(x, 5.5, z);
        eye.lookAt(x - Math.sin(yaw) * Math.cos(pitch), 5.5 + Math.sin(pitch), z - Math.cos(yaw) * Math.cos(pitch));
    }
}
