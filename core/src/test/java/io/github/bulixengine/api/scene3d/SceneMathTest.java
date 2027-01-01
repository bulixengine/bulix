package io.github.bulixengine.api.scene3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.scene3d.material.BufferAttribute;
import io.github.bulixengine.api.scene3d.math.Box3;
import io.github.bulixengine.api.scene3d.math.Color;
import io.github.bulixengine.api.scene3d.math.Matrix4;
import io.github.bulixengine.api.scene3d.math.Quaternion;
import io.github.bulixengine.api.scene3d.math.Ray;
import io.github.bulixengine.api.scene3d.math.Vector3;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** BX-213A: 3D の数の型（純 Java）の不変条件。 */
class SceneMathTest {
    private final Random r = new Random(11);

    private Vector3 v() { return new Vector3(r.nextDouble() * 6 - 3, r.nextDouble() * 6 - 3, r.nextDouble() * 6 - 3); }

    private Quaternion q() { return new Quaternion().setFromAxisAngle(v(), r.nextDouble() * 10 - 5); }

    private static void same(Vector3 a, Vector3 b) { assertEquals(0, a.distanceTo(b), 1e-9, a + " と " + b); }

    @Test
    void rotationsKeepLengthsAndCompose() {
        for (int i = 0; i < 200; i++) {
            Vector3 p = v();
            Quaternion a = q(), b = q();
            assertEquals(p.length(), p.copy().applyQuaternion(a).length(), 1e-9);
            same(p.copy().applyQuaternion(b).applyQuaternion(a), p.copy().applyQuaternion(a.copy().multiply(b)));
            same(p, p.copy().applyQuaternion(a).applyQuaternion(a.copy().conjugate()));
            assertEquals(a.copy().multiply(b), b.copy().premultiply(a));
        }
    }

    @Test
    void fixedAxisRotationIsZTimesYTimesX() {
        for (int i = 0; i < 100; i++) {
            double x = r.nextDouble() * 6 - 3, y = r.nextDouble() * 6 - 3, z = r.nextDouble() * 6 - 3;
            Quaternion want = new Quaternion().setFromAxisAngle(new Vector3(0, 0, 1), z)
                    .multiply(new Quaternion().setFromAxisAngle(new Vector3(0, 1, 0), y)).multiply(new Quaternion().setFromAxisAngle(new Vector3(1, 0, 0), x));
            assertEquals(1, Math.abs(want.dot(new Quaternion().setFromRotation(x, y, z))), 1e-12);
        }
    }

    @Test
    void theShortestRotationMapsOneDirectionToTheOther() {
        for (int i = 0; i < 200; i++) {
            Vector3 a = v(), b = i % 5 == 0 ? a.copy().multiply(-2) : i % 7 == 0 ? a.copy() : v();
            same(b.copy().normalize(), a.copy().normalize().applyQuaternion(new Quaternion().setFromUnitVectors(a, b)));
        }
    }

    @Test
    void slerpTurnsAtAConstantRateTheShortWay() {
        for (int i = 0; i < 100; i++) {
            Quaternion a = q(), b = q();
            double whole = Math.acos(Math.min(1, Math.abs(a.dot(b))));
            for (double t : new double[] {0, 0.25, 0.5, 1}) {
                Quaternion m = a.copy().slerp(b, t);
                assertEquals(1, m.length(), 1e-12);
                assertEquals(whole * t, Math.acos(Math.min(1, Math.abs(a.dot(m)))), 1e-6);
            }
        }
    }

    @Test
    void matricesComposeInvertAndMultiply() {
        for (int i = 0; i < 100; i++) {
            Vector3 p = v(), t = v(), s = new Vector3(0.2 + r.nextDouble(), 0.2 + r.nextDouble(), -0.2 - r.nextDouble());
            Quaternion q = q();
            Matrix4 m = new Matrix4().compose(t, q, s), n = new Matrix4().compose(v(), q(), new Vector3(1, 2, 3));
            Vector3 want = new Vector3(p.x() * s.x(), p.y() * s.y(), p.z() * s.z()).applyQuaternion(q).add(t);
            same(want, p.copy().applyMatrix4(m));
            same(p, p.copy().applyMatrix4(m).applyMatrix4(m.copy().invert()));
            same(p.copy().applyMatrix4(n).applyMatrix4(m), p.copy().applyMatrix4(m.copy().multiply(n)));
            assertEquals(m.copy().multiply(n), n.copy().premultiply(m));
            assertEquals(s.x() * s.y() * s.z(), m.determinant(), 1e-9);
        }
        Matrix4 flat = new Matrix4().set(2, 2, 0), before = flat.copy();
        assertThrows(ArithmeticException.class, flat::invert);
        assertEquals(before, flat);
        assertEquals(0, flat.determinant());
        assertThrows(IndexOutOfBoundsException.class, () -> flat.get(4, 0));
    }

    @Test
    void vectorsHaveTheUsualProducts() {
        Vector3 x = new Vector3(1, 0, 0), y = new Vector3(0, 1, 0);
        assertEquals(new Vector3(0, 0, 1), x.copy().cross(y));
        assertEquals(0, x.dot(y));
        assertEquals(new Vector3(0.5, 0.5, 0), x.copy().lerp(y, 0.5));
        assertEquals(new Vector3(), new Vector3().normalize());
    }

    @Test
    void colorsConvertHexAndHsl() {
        assertEquals(0x336699, new Color(0x336699).getHex());
        assertEquals(0xFF0000, new Color().setHsl(0, 1, 0.5).getHex());
        assertEquals(0x00FF00, new Color().setHsl(1 / 3.0, 1, 0.5).getHex());
        assertEquals(0x0000FF, new Color().setHsl(-1 / 3.0, 1, 0.5).getHex());
        assertEquals(0xFFFF00, new Color().setHsl(1 / 6.0, 1, 0.5).getHex());
        assertEquals(0x808080, new Color().setHsl(0.7, 0, 0.5).getHex());
        assertEquals(new Color(1, 0, 0.5), new Color(3, -1, 0.5), "範囲の外は端へ");
        assertEquals("#336699", new Color(0x336699).toString());
    }

    @Test
    void bufferAttributesShareTheArray() {
        float[] in = {1, 2, 3, 4, 5, 6};
        BufferAttribute a = new BufferAttribute(in, 3);
        assertSame(in, a.getArray());
        assertEquals(2, a.getCount());
        assertEquals(3, a.getItemSize());
        assertThrows(IllegalArgumentException.class, () -> new BufferAttribute(new float[4], 3));
    }

    @Test
    void aBoxHoldsItsPointsAndMovesWithAMatrix() {
        Box3 b = new Box3();
        assertTrue(b.isEmpty());
        assertFalse(b.containsPoint(new Vector3()));
        assertFalse(b.intersectsBox(new Box3(new Vector3(-9, -9, -9), new Vector3(9, 9, 9))));
        assertEquals(new Vector3(), b.getSize(new Vector3()));
        assertTrue(b.copy().applyMatrix4(new Matrix4()).isEmpty());
        b.expandByPoint(new Vector3(1, 2, 3)).expandByPoint(new Vector3(-1, 0, 5));
        assertEquals(new Vector3(0, 1, 4), b.getCenter(new Vector3()));
        assertEquals(new Vector3(2, 2, 2), b.getSize(new Vector3()));
        assertTrue(b.containsPoint(new Vector3(1, 2, 3)));
        assertFalse(b.containsPoint(new Vector3(1.01, 2, 3)));
        assertTrue(b.intersectsBox(new Box3(new Vector3(1, 2, 5), new Vector3(9, 9, 9))), "角が触れる");
        assertEquals(b, b.copy().union(new Box3()));
        assertTrue(new Box3(new Vector3(1, 0, 0), new Vector3(0, 1, 1)).isEmpty());
        Matrix4 m = new Matrix4().compose(new Vector3(10, 0, 0), new Quaternion().setFromAxisAngle(new Vector3(0, 0, 1), 0.7), new Vector3(2, 1, 1));
        Box3 moved = b.copy().applyMatrix4(m);
        for (int i = 0; i < 8; i++) {
            Vector3 corner = new Vector3((i & 1) == 0 ? -1 : 1, (i & 2) == 0 ? 0 : 2, (i & 4) == 0 ? 3 : 5).applyMatrix4(m);
            assertTrue(moved.copy().union(new Box3(corner, corner)).getSize(new Vector3()).distanceTo(moved.getSize(new Vector3())) < 1e-12, "隅が入る");
        }
    }

    @Test
    void aRayMeetsPlanesAndBoxes() {
        Ray r = new Ray(new Vector3(0, 10, 0), new Vector3(3, -4, 0));
        assertEquals(0, r.at(5, new Vector3()).distanceTo(new Vector3(3, 6, 0)), 1e-12);
        assertEquals(0, r.intersectPlane(new Vector3(0, 1, 0), 0, new Vector3()).distanceTo(new Vector3(7.5, 0, 0)), 1e-12);
        assertNull(r.intersectPlane(new Vector3(0, 1, 0), 20, new Vector3()), "始点の後ろ");
        assertNull(r.intersectPlane(new Vector3(0, 0, 1), 1, new Vector3()), "平行");
        Box3 b = new Box3(new Vector3(2, 0, -1), new Vector3(4, 8, 1));
        assertEquals(0, r.intersectBox(b, new Vector3()).distanceTo(new Vector3(2, 10 - 8.0 / 3, 0)), 1e-12);
        assertNull(new Ray(new Vector3(0, 10, 2), new Vector3(3, -4, 0)).intersectBox(b, new Vector3()));
        assertNull(new Ray(new Vector3(0, 10, 0), new Vector3(-3, 4, 0)).intersectBox(b, new Vector3()));
        assertEquals(new Vector3(3, 1, 0), new Ray(new Vector3(3, 1, 0), new Vector3(1, 0, 0)).intersectBox(b, new Vector3()), "箱の中から");
        assertThrows(IllegalArgumentException.class, () -> new Ray(new Vector3(), new Vector3()));
    }
}
