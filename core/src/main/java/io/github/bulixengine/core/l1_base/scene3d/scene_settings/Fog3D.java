package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/**
 * 霧の距離の測り方（並びは GPU へ渡す番号）: 視点からの直線の距離か、水平の距離と高さの差の大きい方（円筒。真上や真下の物が、同じ水平の距離の
 * 物より濃くならない）。正投影のカメラは、どちらも奥行きで測る。
 */
public enum Fog3D { NONE, SPHERE, CYLINDER }
