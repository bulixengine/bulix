// 生成物: scripts/file-generation/GenWaylandProtocols.java が scripts/file-generation/wayland の XML と scripts/file-generation/wayland/wayland-interfaces.txt から作った。
// 手で直さない（WlProtocolTest が生成し直して比べる）。
package io.github.bulixengine.desktop.wayland.wire_protocol;

import java.util.List;

/**
 * Wayland のホストが使う interface 39 個の呼び出しの表（計画書 §3.8 BX-258）: 名前・版・要求と出来事（名前・署名・
 * 引数の interface・壊す要求か。{@link WlMessage#list} の 4 つ組）と、要求の番号（{@code 名前_要求}）・出来事の番号（{@code 名前_EV_出来事}）・
 * 列挙の値（{@code 名前_列挙_値}）。{@link WlInterfaces} がこの表から {@code struct wl_interface} を作る。
 */
public final class WlProtocol {
    private WlProtocol() {}

    // ---- wl_display（wayland.xml）
    public static final WlInterface WL_DISPLAY = new WlInterface("wl_display", 1,
            WlMessage.list(
                    "sync", "n", "wl_callback", "",
                    "get_registry", "n", "wl_registry", ""),
            WlMessage.list(
                    "error", "ous", ". . .", "",
                    "delete_id", "u", ".", ""));
    public static final int WL_DISPLAY_SYNC = 0, WL_DISPLAY_GET_REGISTRY = 1;
    public static final int WL_DISPLAY_EV_ERROR = 0, WL_DISPLAY_EV_DELETE_ID = 1;
    public static final int WL_DISPLAY_ERROR_INVALID_OBJECT = 0, WL_DISPLAY_ERROR_INVALID_METHOD = 1,
            WL_DISPLAY_ERROR_NO_MEMORY = 2, WL_DISPLAY_ERROR_IMPLEMENTATION = 3;

    // ---- wl_registry（wayland.xml）
    public static final WlInterface WL_REGISTRY = new WlInterface("wl_registry", 1,
            WlMessage.list(
                    "bind", "usun", ". . . .", ""),
            WlMessage.list(
                    "global", "usu", ". . .", "",
                    "global_remove", "u", ".", ""));
    public static final int WL_REGISTRY_BIND = 0;
    public static final int WL_REGISTRY_EV_GLOBAL = 0, WL_REGISTRY_EV_GLOBAL_REMOVE = 1;

    // ---- wl_callback（wayland.xml）
    public static final WlInterface WL_CALLBACK = new WlInterface("wl_callback", 1,
            WlMessage.list(),
            WlMessage.list(
                    "done", "u", ".", "d"));
    public static final int WL_CALLBACK_EV_DONE = 0;

    // ---- wl_compositor（wayland.xml）
    public static final WlInterface WL_COMPOSITOR = new WlInterface("wl_compositor", 6,
            WlMessage.list(
                    "create_surface", "n", "wl_surface", "",
                    "create_region", "n", "wl_region", ""),
            WlMessage.list());
    public static final int WL_COMPOSITOR_CREATE_SURFACE = 0, WL_COMPOSITOR_CREATE_REGION = 1;

    // ---- wl_shm_pool（wayland.xml）
    public static final WlInterface WL_SHM_POOL = new WlInterface("wl_shm_pool", 1,
            WlMessage.list(
                    "create_buffer", "niiiiu", "wl_buffer . . . . .", "",
                    "destroy", "", "", "d",
                    "resize", "i", ".", ""),
            WlMessage.list());
    public static final int WL_SHM_POOL_CREATE_BUFFER = 0, WL_SHM_POOL_DESTROY = 1, WL_SHM_POOL_RESIZE = 2;

    // ---- wl_shm（wayland.xml）
    public static final WlInterface WL_SHM = new WlInterface("wl_shm", 1,
            WlMessage.list(
                    "create_pool", "nhi", "wl_shm_pool . .", ""),
            WlMessage.list(
                    "format", "u", ".", ""));
    public static final int WL_SHM_CREATE_POOL = 0;
    public static final int WL_SHM_EV_FORMAT = 0;
    public static final int WL_SHM_ERROR_INVALID_FORMAT = 0, WL_SHM_ERROR_INVALID_STRIDE = 1, WL_SHM_ERROR_INVALID_FD = 2;
    public static final int WL_SHM_FORMAT_ARGB8888 = 0, WL_SHM_FORMAT_XRGB8888 = 1, WL_SHM_FORMAT_C8 = 0x20203843,
            WL_SHM_FORMAT_RGB332 = 0x38424752, WL_SHM_FORMAT_BGR233 = 0x38524742, WL_SHM_FORMAT_XRGB4444 = 0x32315258,
            WL_SHM_FORMAT_XBGR4444 = 0x32314258, WL_SHM_FORMAT_RGBX4444 = 0x32315852, WL_SHM_FORMAT_BGRX4444 = 0x32315842,
            WL_SHM_FORMAT_ARGB4444 = 0x32315241, WL_SHM_FORMAT_ABGR4444 = 0x32314241, WL_SHM_FORMAT_RGBA4444 = 0x32314152,
            WL_SHM_FORMAT_BGRA4444 = 0x32314142, WL_SHM_FORMAT_XRGB1555 = 0x35315258, WL_SHM_FORMAT_XBGR1555 = 0x35314258,
            WL_SHM_FORMAT_RGBX5551 = 0x35315852, WL_SHM_FORMAT_BGRX5551 = 0x35315842, WL_SHM_FORMAT_ARGB1555 = 0x35315241,
            WL_SHM_FORMAT_ABGR1555 = 0x35314241, WL_SHM_FORMAT_RGBA5551 = 0x35314152, WL_SHM_FORMAT_BGRA5551 = 0x35314142,
            WL_SHM_FORMAT_RGB565 = 0x36314752, WL_SHM_FORMAT_BGR565 = 0x36314742, WL_SHM_FORMAT_RGB888 = 0x34324752,
            WL_SHM_FORMAT_BGR888 = 0x34324742, WL_SHM_FORMAT_XBGR8888 = 0x34324258, WL_SHM_FORMAT_RGBX8888 = 0x34325852,
            WL_SHM_FORMAT_BGRX8888 = 0x34325842, WL_SHM_FORMAT_ABGR8888 = 0x34324241, WL_SHM_FORMAT_RGBA8888 = 0x34324152,
            WL_SHM_FORMAT_BGRA8888 = 0x34324142, WL_SHM_FORMAT_XRGB2101010 = 0x30335258, WL_SHM_FORMAT_XBGR2101010 = 0x30334258,
            WL_SHM_FORMAT_RGBX1010102 = 0x30335852, WL_SHM_FORMAT_BGRX1010102 = 0x30335842, WL_SHM_FORMAT_ARGB2101010 = 0x30335241,
            WL_SHM_FORMAT_ABGR2101010 = 0x30334241, WL_SHM_FORMAT_RGBA1010102 = 0x30334152, WL_SHM_FORMAT_BGRA1010102 = 0x30334142,
            WL_SHM_FORMAT_YUYV = 0x56595559, WL_SHM_FORMAT_YVYU = 0x55595659, WL_SHM_FORMAT_UYVY = 0x59565955,
            WL_SHM_FORMAT_VYUY = 0x59555956, WL_SHM_FORMAT_AYUV = 0x56555941, WL_SHM_FORMAT_NV12 = 0x3231564E,
            WL_SHM_FORMAT_NV21 = 0x3132564E, WL_SHM_FORMAT_NV16 = 0x3631564E, WL_SHM_FORMAT_NV61 = 0x3136564E,
            WL_SHM_FORMAT_YUV410 = 0x39565559, WL_SHM_FORMAT_YVU410 = 0x39555659, WL_SHM_FORMAT_YUV411 = 0x31315559,
            WL_SHM_FORMAT_YVU411 = 0x31315659, WL_SHM_FORMAT_YUV420 = 0x32315559, WL_SHM_FORMAT_YVU420 = 0x32315659,
            WL_SHM_FORMAT_YUV422 = 0x36315559, WL_SHM_FORMAT_YVU422 = 0x36315659, WL_SHM_FORMAT_YUV444 = 0x34325559,
            WL_SHM_FORMAT_YVU444 = 0x34325659, WL_SHM_FORMAT_R8 = 0x20203852, WL_SHM_FORMAT_R16 = 0x20363152,
            WL_SHM_FORMAT_RG88 = 0x38384752, WL_SHM_FORMAT_GR88 = 0x38385247, WL_SHM_FORMAT_RG1616 = 0x32334752,
            WL_SHM_FORMAT_GR1616 = 0x32335247, WL_SHM_FORMAT_XRGB16161616F = 0x48345258, WL_SHM_FORMAT_XBGR16161616F = 0x48344258,
            WL_SHM_FORMAT_ARGB16161616F = 0x48345241, WL_SHM_FORMAT_ABGR16161616F = 0x48344241,
            WL_SHM_FORMAT_XYUV8888 = 0x56555958, WL_SHM_FORMAT_VUY888 = 0x34325556, WL_SHM_FORMAT_VUY101010 = 0x30335556,
            WL_SHM_FORMAT_Y210 = 0x30313259, WL_SHM_FORMAT_Y212 = 0x32313259, WL_SHM_FORMAT_Y216 = 0x36313259,
            WL_SHM_FORMAT_Y410 = 0x30313459, WL_SHM_FORMAT_Y412 = 0x32313459, WL_SHM_FORMAT_Y416 = 0x36313459,
            WL_SHM_FORMAT_XVYU2101010 = 0x30335658, WL_SHM_FORMAT_XVYU12_16161616 = 0x36335658,
            WL_SHM_FORMAT_XVYU16161616 = 0x38345658, WL_SHM_FORMAT_Y0L0 = 0x304C3059, WL_SHM_FORMAT_X0L0 = 0x304C3058,
            WL_SHM_FORMAT_Y0L2 = 0x324C3059, WL_SHM_FORMAT_X0L2 = 0x324C3058, WL_SHM_FORMAT_YUV420_8BIT = 0x38305559,
            WL_SHM_FORMAT_YUV420_10BIT = 0x30315559, WL_SHM_FORMAT_XRGB8888_A8 = 0x38415258,
            WL_SHM_FORMAT_XBGR8888_A8 = 0x38414258, WL_SHM_FORMAT_RGBX8888_A8 = 0x38415852, WL_SHM_FORMAT_BGRX8888_A8 = 0x38415842,
            WL_SHM_FORMAT_RGB888_A8 = 0x38413852, WL_SHM_FORMAT_BGR888_A8 = 0x38413842, WL_SHM_FORMAT_RGB565_A8 = 0x38413552,
            WL_SHM_FORMAT_BGR565_A8 = 0x38413542, WL_SHM_FORMAT_NV24 = 0x3432564E, WL_SHM_FORMAT_NV42 = 0x3234564E,
            WL_SHM_FORMAT_P210 = 0x30313250, WL_SHM_FORMAT_P010 = 0x30313050, WL_SHM_FORMAT_P012 = 0x32313050,
            WL_SHM_FORMAT_P016 = 0x36313050, WL_SHM_FORMAT_AXBXGXRX106106106106 = 0x30314241, WL_SHM_FORMAT_NV15 = 0x3531564E,
            WL_SHM_FORMAT_Q410 = 0x30313451, WL_SHM_FORMAT_Q401 = 0x31303451, WL_SHM_FORMAT_XRGB16161616 = 0x38345258,
            WL_SHM_FORMAT_XBGR16161616 = 0x38344258, WL_SHM_FORMAT_ARGB16161616 = 0x38345241,
            WL_SHM_FORMAT_ABGR16161616 = 0x38344241;

    // ---- wl_buffer（wayland.xml）
    public static final WlInterface WL_BUFFER = new WlInterface("wl_buffer", 1,
            WlMessage.list(
                    "destroy", "", "", "d"),
            WlMessage.list(
                    "release", "", "", ""));
    public static final int WL_BUFFER_DESTROY = 0;
    public static final int WL_BUFFER_EV_RELEASE = 0;

    // ---- wl_data_offer（wayland.xml）
    public static final WlInterface WL_DATA_OFFER = new WlInterface("wl_data_offer", 3,
            WlMessage.list(
                    "accept", "u?s", ". .", "",
                    "receive", "sh", ". .", "",
                    "destroy", "", "", "d",
                    "finish", "3", "", "",
                    "set_actions", "3uu", ". .", ""),
            WlMessage.list(
                    "offer", "s", ".", "",
                    "source_actions", "3u", ".", "",
                    "action", "3u", ".", ""));
    public static final int WL_DATA_OFFER_ACCEPT = 0, WL_DATA_OFFER_RECEIVE = 1, WL_DATA_OFFER_DESTROY = 2,
            WL_DATA_OFFER_FINISH = 3, WL_DATA_OFFER_SET_ACTIONS = 4;
    public static final int WL_DATA_OFFER_EV_OFFER = 0, WL_DATA_OFFER_EV_SOURCE_ACTIONS = 1, WL_DATA_OFFER_EV_ACTION = 2;
    public static final int WL_DATA_OFFER_ERROR_INVALID_FINISH = 0, WL_DATA_OFFER_ERROR_INVALID_ACTION_MASK = 1,
            WL_DATA_OFFER_ERROR_INVALID_ACTION = 2, WL_DATA_OFFER_ERROR_INVALID_OFFER = 3;

    // ---- wl_data_source（wayland.xml）
    public static final WlInterface WL_DATA_SOURCE = new WlInterface("wl_data_source", 3,
            WlMessage.list(
                    "offer", "s", ".", "",
                    "destroy", "", "", "d",
                    "set_actions", "3u", ".", ""),
            WlMessage.list(
                    "target", "?s", ".", "",
                    "send", "sh", ". .", "",
                    "cancelled", "", "", "",
                    "dnd_drop_performed", "3", "", "",
                    "dnd_finished", "3", "", "",
                    "action", "3u", ".", ""));
    public static final int WL_DATA_SOURCE_OFFER = 0, WL_DATA_SOURCE_DESTROY = 1, WL_DATA_SOURCE_SET_ACTIONS = 2;
    public static final int WL_DATA_SOURCE_EV_TARGET = 0, WL_DATA_SOURCE_EV_SEND = 1, WL_DATA_SOURCE_EV_CANCELLED = 2,
            WL_DATA_SOURCE_EV_DND_DROP_PERFORMED = 3, WL_DATA_SOURCE_EV_DND_FINISHED = 4, WL_DATA_SOURCE_EV_ACTION = 5;
    public static final int WL_DATA_SOURCE_ERROR_INVALID_ACTION_MASK = 0, WL_DATA_SOURCE_ERROR_INVALID_SOURCE = 1;

    // ---- wl_data_device（wayland.xml）
    public static final WlInterface WL_DATA_DEVICE = new WlInterface("wl_data_device", 3,
            WlMessage.list(
                    "start_drag", "?oo?ou", "wl_data_source wl_surface wl_surface .", "",
                    "set_selection", "?ou", "wl_data_source .", "",
                    "release", "2", "", "d"),
            WlMessage.list(
                    "data_offer", "n", "wl_data_offer", "",
                    "enter", "uoff?o", ". wl_surface . . wl_data_offer", "",
                    "leave", "", "", "",
                    "motion", "uff", ". . .", "",
                    "drop", "", "", "",
                    "selection", "?o", "wl_data_offer", ""));
    public static final int WL_DATA_DEVICE_START_DRAG = 0, WL_DATA_DEVICE_SET_SELECTION = 1, WL_DATA_DEVICE_RELEASE = 2;
    public static final int WL_DATA_DEVICE_EV_DATA_OFFER = 0, WL_DATA_DEVICE_EV_ENTER = 1, WL_DATA_DEVICE_EV_LEAVE = 2,
            WL_DATA_DEVICE_EV_MOTION = 3, WL_DATA_DEVICE_EV_DROP = 4, WL_DATA_DEVICE_EV_SELECTION = 5;
    public static final int WL_DATA_DEVICE_ERROR_ROLE = 0;

    // ---- wl_data_device_manager（wayland.xml）
    public static final WlInterface WL_DATA_DEVICE_MANAGER = new WlInterface("wl_data_device_manager", 3,
            WlMessage.list(
                    "create_data_source", "n", "wl_data_source", "",
                    "get_data_device", "no", "wl_data_device wl_seat", ""),
            WlMessage.list());
    public static final int WL_DATA_DEVICE_MANAGER_CREATE_DATA_SOURCE = 0, WL_DATA_DEVICE_MANAGER_GET_DATA_DEVICE = 1;
    public static final int WL_DATA_DEVICE_MANAGER_DND_ACTION_NONE = 0, WL_DATA_DEVICE_MANAGER_DND_ACTION_COPY = 1,
            WL_DATA_DEVICE_MANAGER_DND_ACTION_MOVE = 2, WL_DATA_DEVICE_MANAGER_DND_ACTION_ASK = 4;

    // ---- wl_surface（wayland.xml）
    public static final WlInterface WL_SURFACE = new WlInterface("wl_surface", 6,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "attach", "?oii", "wl_buffer . .", "",
                    "damage", "iiii", ". . . .", "",
                    "frame", "n", "wl_callback", "",
                    "set_opaque_region", "?o", "wl_region", "",
                    "set_input_region", "?o", "wl_region", "",
                    "commit", "", "", "",
                    "set_buffer_transform", "2i", ".", "",
                    "set_buffer_scale", "3i", ".", "",
                    "damage_buffer", "4iiii", ". . . .", "",
                    "offset", "5ii", ". .", ""),
            WlMessage.list(
                    "enter", "o", "wl_output", "",
                    "leave", "o", "wl_output", "",
                    "preferred_buffer_scale", "6i", ".", "",
                    "preferred_buffer_transform", "6u", ".", ""));
    public static final int WL_SURFACE_DESTROY = 0, WL_SURFACE_ATTACH = 1, WL_SURFACE_DAMAGE = 2, WL_SURFACE_FRAME = 3,
            WL_SURFACE_SET_OPAQUE_REGION = 4, WL_SURFACE_SET_INPUT_REGION = 5, WL_SURFACE_COMMIT = 6,
            WL_SURFACE_SET_BUFFER_TRANSFORM = 7, WL_SURFACE_SET_BUFFER_SCALE = 8, WL_SURFACE_DAMAGE_BUFFER = 9,
            WL_SURFACE_OFFSET = 10;
    public static final int WL_SURFACE_EV_ENTER = 0, WL_SURFACE_EV_LEAVE = 1, WL_SURFACE_EV_PREFERRED_BUFFER_SCALE = 2,
            WL_SURFACE_EV_PREFERRED_BUFFER_TRANSFORM = 3;
    public static final int WL_SURFACE_ERROR_INVALID_SCALE = 0, WL_SURFACE_ERROR_INVALID_TRANSFORM = 1,
            WL_SURFACE_ERROR_INVALID_SIZE = 2, WL_SURFACE_ERROR_INVALID_OFFSET = 3, WL_SURFACE_ERROR_DEFUNCT_ROLE_OBJECT = 4;

    // ---- wl_seat（wayland.xml）
    public static final WlInterface WL_SEAT = new WlInterface("wl_seat", 9,
            WlMessage.list(
                    "get_pointer", "n", "wl_pointer", "",
                    "get_keyboard", "n", "wl_keyboard", "",
                    "get_touch", "n", ".", "",
                    "release", "5", "", "d"),
            WlMessage.list(
                    "capabilities", "u", ".", "",
                    "name", "2s", ".", ""));
    public static final int WL_SEAT_GET_POINTER = 0, WL_SEAT_GET_KEYBOARD = 1, WL_SEAT_GET_TOUCH = 2, WL_SEAT_RELEASE = 3;
    public static final int WL_SEAT_EV_CAPABILITIES = 0, WL_SEAT_EV_NAME = 1;
    public static final int WL_SEAT_CAPABILITY_POINTER = 1, WL_SEAT_CAPABILITY_KEYBOARD = 2, WL_SEAT_CAPABILITY_TOUCH = 4;
    public static final int WL_SEAT_ERROR_MISSING_CAPABILITY = 0;

    // ---- wl_pointer（wayland.xml）
    public static final WlInterface WL_POINTER = new WlInterface("wl_pointer", 9,
            WlMessage.list(
                    "set_cursor", "u?oii", ". wl_surface . .", "",
                    "release", "3", "", "d"),
            WlMessage.list(
                    "enter", "uoff", ". wl_surface . .", "",
                    "leave", "uo", ". wl_surface", "",
                    "motion", "uff", ". . .", "",
                    "button", "uuuu", ". . . .", "",
                    "axis", "uuf", ". . .", "",
                    "frame", "5", "", "",
                    "axis_source", "5u", ".", "",
                    "axis_stop", "5uu", ". .", "",
                    "axis_discrete", "5ui", ". .", "",
                    "axis_value120", "8ui", ". .", "",
                    "axis_relative_direction", "9uu", ". .", ""));
    public static final int WL_POINTER_SET_CURSOR = 0, WL_POINTER_RELEASE = 1;
    public static final int WL_POINTER_EV_ENTER = 0, WL_POINTER_EV_LEAVE = 1, WL_POINTER_EV_MOTION = 2, WL_POINTER_EV_BUTTON = 3,
            WL_POINTER_EV_AXIS = 4, WL_POINTER_EV_FRAME = 5, WL_POINTER_EV_AXIS_SOURCE = 6, WL_POINTER_EV_AXIS_STOP = 7,
            WL_POINTER_EV_AXIS_DISCRETE = 8, WL_POINTER_EV_AXIS_VALUE120 = 9, WL_POINTER_EV_AXIS_RELATIVE_DIRECTION = 10;
    public static final int WL_POINTER_ERROR_ROLE = 0;
    public static final int WL_POINTER_BUTTON_STATE_RELEASED = 0, WL_POINTER_BUTTON_STATE_PRESSED = 1;
    public static final int WL_POINTER_AXIS_VERTICAL_SCROLL = 0, WL_POINTER_AXIS_HORIZONTAL_SCROLL = 1;
    public static final int WL_POINTER_AXIS_SOURCE_WHEEL = 0, WL_POINTER_AXIS_SOURCE_FINGER = 1,
            WL_POINTER_AXIS_SOURCE_CONTINUOUS = 2, WL_POINTER_AXIS_SOURCE_WHEEL_TILT = 3;
    public static final int WL_POINTER_AXIS_RELATIVE_DIRECTION_IDENTICAL = 0, WL_POINTER_AXIS_RELATIVE_DIRECTION_INVERTED = 1;

    // ---- wl_keyboard（wayland.xml）
    public static final WlInterface WL_KEYBOARD = new WlInterface("wl_keyboard", 9,
            WlMessage.list(
                    "release", "3", "", "d"),
            WlMessage.list(
                    "keymap", "uhu", ". . .", "",
                    "enter", "uoa", ". wl_surface .", "",
                    "leave", "uo", ". wl_surface", "",
                    "key", "uuuu", ". . . .", "",
                    "modifiers", "uuuuu", ". . . . .", "",
                    "repeat_info", "4ii", ". .", ""));
    public static final int WL_KEYBOARD_RELEASE = 0;
    public static final int WL_KEYBOARD_EV_KEYMAP = 0, WL_KEYBOARD_EV_ENTER = 1, WL_KEYBOARD_EV_LEAVE = 2, WL_KEYBOARD_EV_KEY = 3,
            WL_KEYBOARD_EV_MODIFIERS = 4, WL_KEYBOARD_EV_REPEAT_INFO = 5;
    public static final int WL_KEYBOARD_KEYMAP_FORMAT_NO_KEYMAP = 0, WL_KEYBOARD_KEYMAP_FORMAT_XKB_V1 = 1;
    public static final int WL_KEYBOARD_KEY_STATE_RELEASED = 0, WL_KEYBOARD_KEY_STATE_PRESSED = 1;

    // ---- wl_output（wayland.xml）
    public static final WlInterface WL_OUTPUT = new WlInterface("wl_output", 4,
            WlMessage.list(
                    "release", "3", "", "d"),
            WlMessage.list(
                    "geometry", "iiiiissi", ". . . . . . . .", "",
                    "mode", "uiii", ". . . .", "",
                    "done", "2", "", "",
                    "scale", "2i", ".", "",
                    "name", "4s", ".", "",
                    "description", "4s", ".", ""));
    public static final int WL_OUTPUT_RELEASE = 0;
    public static final int WL_OUTPUT_EV_GEOMETRY = 0, WL_OUTPUT_EV_MODE = 1, WL_OUTPUT_EV_DONE = 2, WL_OUTPUT_EV_SCALE = 3,
            WL_OUTPUT_EV_NAME = 4, WL_OUTPUT_EV_DESCRIPTION = 5;
    public static final int WL_OUTPUT_SUBPIXEL_UNKNOWN = 0, WL_OUTPUT_SUBPIXEL_NONE = 1, WL_OUTPUT_SUBPIXEL_HORIZONTAL_RGB = 2,
            WL_OUTPUT_SUBPIXEL_HORIZONTAL_BGR = 3, WL_OUTPUT_SUBPIXEL_VERTICAL_RGB = 4, WL_OUTPUT_SUBPIXEL_VERTICAL_BGR = 5;
    public static final int WL_OUTPUT_TRANSFORM_NORMAL = 0, WL_OUTPUT_TRANSFORM_90 = 1, WL_OUTPUT_TRANSFORM_180 = 2,
            WL_OUTPUT_TRANSFORM_270 = 3, WL_OUTPUT_TRANSFORM_FLIPPED = 4, WL_OUTPUT_TRANSFORM_FLIPPED_90 = 5,
            WL_OUTPUT_TRANSFORM_FLIPPED_180 = 6, WL_OUTPUT_TRANSFORM_FLIPPED_270 = 7;
    public static final int WL_OUTPUT_MODE_CURRENT = 1, WL_OUTPUT_MODE_PREFERRED = 2;

    // ---- wl_region（wayland.xml）
    public static final WlInterface WL_REGION = new WlInterface("wl_region", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "add", "iiii", ". . . .", "",
                    "subtract", "iiii", ". . . .", ""),
            WlMessage.list());
    public static final int WL_REGION_DESTROY = 0, WL_REGION_ADD = 1, WL_REGION_SUBTRACT = 2;

    // ---- wl_subcompositor（wayland.xml）
    public static final WlInterface WL_SUBCOMPOSITOR = new WlInterface("wl_subcompositor", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "get_subsurface", "noo", "wl_subsurface wl_surface wl_surface", ""),
            WlMessage.list());
    public static final int WL_SUBCOMPOSITOR_DESTROY = 0, WL_SUBCOMPOSITOR_GET_SUBSURFACE = 1;
    public static final int WL_SUBCOMPOSITOR_ERROR_BAD_SURFACE = 0, WL_SUBCOMPOSITOR_ERROR_BAD_PARENT = 1;

    // ---- wl_subsurface（wayland.xml）
    public static final WlInterface WL_SUBSURFACE = new WlInterface("wl_subsurface", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "set_position", "ii", ". .", "",
                    "place_above", "o", "wl_surface", "",
                    "place_below", "o", "wl_surface", "",
                    "set_sync", "", "", "",
                    "set_desync", "", "", ""),
            WlMessage.list());
    public static final int WL_SUBSURFACE_DESTROY = 0, WL_SUBSURFACE_SET_POSITION = 1, WL_SUBSURFACE_PLACE_ABOVE = 2,
            WL_SUBSURFACE_PLACE_BELOW = 3, WL_SUBSURFACE_SET_SYNC = 4, WL_SUBSURFACE_SET_DESYNC = 5;
    public static final int WL_SUBSURFACE_ERROR_BAD_SURFACE = 0;

    // ---- xdg_wm_base（xdg-shell.xml）
    public static final WlInterface XDG_WM_BASE = new WlInterface("xdg_wm_base", 7,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "create_positioner", "n", "xdg_positioner", "",
                    "get_xdg_surface", "no", "xdg_surface wl_surface", "",
                    "pong", "u", ".", ""),
            WlMessage.list(
                    "ping", "u", ".", ""));
    public static final int XDG_WM_BASE_DESTROY = 0, XDG_WM_BASE_CREATE_POSITIONER = 1, XDG_WM_BASE_GET_XDG_SURFACE = 2,
            XDG_WM_BASE_PONG = 3;
    public static final int XDG_WM_BASE_EV_PING = 0;
    public static final int XDG_WM_BASE_ERROR_ROLE = 0, XDG_WM_BASE_ERROR_DEFUNCT_SURFACES = 1,
            XDG_WM_BASE_ERROR_NOT_THE_TOPMOST_POPUP = 2, XDG_WM_BASE_ERROR_INVALID_POPUP_PARENT = 3,
            XDG_WM_BASE_ERROR_INVALID_SURFACE_STATE = 4, XDG_WM_BASE_ERROR_INVALID_POSITIONER = 5,
            XDG_WM_BASE_ERROR_UNRESPONSIVE = 6;

    // ---- xdg_positioner（xdg-shell.xml）
    public static final WlInterface XDG_POSITIONER = new WlInterface("xdg_positioner", 7,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "set_size", "ii", ". .", "",
                    "set_anchor_rect", "iiii", ". . . .", "",
                    "set_anchor", "u", ".", "",
                    "set_gravity", "u", ".", "",
                    "set_constraint_adjustment", "u", ".", "",
                    "set_offset", "ii", ". .", "",
                    "set_reactive", "3", "", "",
                    "set_parent_size", "3ii", ". .", "",
                    "set_parent_configure", "3u", ".", ""),
            WlMessage.list());
    public static final int XDG_POSITIONER_DESTROY = 0, XDG_POSITIONER_SET_SIZE = 1, XDG_POSITIONER_SET_ANCHOR_RECT = 2,
            XDG_POSITIONER_SET_ANCHOR = 3, XDG_POSITIONER_SET_GRAVITY = 4, XDG_POSITIONER_SET_CONSTRAINT_ADJUSTMENT = 5,
            XDG_POSITIONER_SET_OFFSET = 6, XDG_POSITIONER_SET_REACTIVE = 7, XDG_POSITIONER_SET_PARENT_SIZE = 8,
            XDG_POSITIONER_SET_PARENT_CONFIGURE = 9;
    public static final int XDG_POSITIONER_ERROR_INVALID_INPUT = 0;
    public static final int XDG_POSITIONER_ANCHOR_NONE = 0, XDG_POSITIONER_ANCHOR_TOP = 1, XDG_POSITIONER_ANCHOR_BOTTOM = 2,
            XDG_POSITIONER_ANCHOR_LEFT = 3, XDG_POSITIONER_ANCHOR_RIGHT = 4, XDG_POSITIONER_ANCHOR_TOP_LEFT = 5,
            XDG_POSITIONER_ANCHOR_BOTTOM_LEFT = 6, XDG_POSITIONER_ANCHOR_TOP_RIGHT = 7, XDG_POSITIONER_ANCHOR_BOTTOM_RIGHT = 8;
    public static final int XDG_POSITIONER_GRAVITY_NONE = 0, XDG_POSITIONER_GRAVITY_TOP = 1, XDG_POSITIONER_GRAVITY_BOTTOM = 2,
            XDG_POSITIONER_GRAVITY_LEFT = 3, XDG_POSITIONER_GRAVITY_RIGHT = 4, XDG_POSITIONER_GRAVITY_TOP_LEFT = 5,
            XDG_POSITIONER_GRAVITY_BOTTOM_LEFT = 6, XDG_POSITIONER_GRAVITY_TOP_RIGHT = 7, XDG_POSITIONER_GRAVITY_BOTTOM_RIGHT = 8;
    public static final int XDG_POSITIONER_CONSTRAINT_ADJUSTMENT_NONE = 0, XDG_POSITIONER_CONSTRAINT_ADJUSTMENT_SLIDE_X = 1,
            XDG_POSITIONER_CONSTRAINT_ADJUSTMENT_SLIDE_Y = 2, XDG_POSITIONER_CONSTRAINT_ADJUSTMENT_FLIP_X = 4,
            XDG_POSITIONER_CONSTRAINT_ADJUSTMENT_FLIP_Y = 8, XDG_POSITIONER_CONSTRAINT_ADJUSTMENT_RESIZE_X = 16,
            XDG_POSITIONER_CONSTRAINT_ADJUSTMENT_RESIZE_Y = 32;

    // ---- xdg_surface（xdg-shell.xml）
    public static final WlInterface XDG_SURFACE = new WlInterface("xdg_surface", 7,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "get_toplevel", "n", "xdg_toplevel", "",
                    "get_popup", "n?oo", "xdg_popup xdg_surface xdg_positioner", "",
                    "set_window_geometry", "iiii", ". . . .", "",
                    "ack_configure", "u", ".", ""),
            WlMessage.list(
                    "configure", "u", ".", ""));
    public static final int XDG_SURFACE_DESTROY = 0, XDG_SURFACE_GET_TOPLEVEL = 1, XDG_SURFACE_GET_POPUP = 2,
            XDG_SURFACE_SET_WINDOW_GEOMETRY = 3, XDG_SURFACE_ACK_CONFIGURE = 4;
    public static final int XDG_SURFACE_EV_CONFIGURE = 0;
    public static final int XDG_SURFACE_ERROR_NOT_CONSTRUCTED = 1, XDG_SURFACE_ERROR_ALREADY_CONSTRUCTED = 2,
            XDG_SURFACE_ERROR_UNCONFIGURED_BUFFER = 3, XDG_SURFACE_ERROR_INVALID_SERIAL = 4, XDG_SURFACE_ERROR_INVALID_SIZE = 5,
            XDG_SURFACE_ERROR_DEFUNCT_ROLE_OBJECT = 6;

    // ---- xdg_toplevel（xdg-shell.xml）
    public static final WlInterface XDG_TOPLEVEL = new WlInterface("xdg_toplevel", 7,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "set_parent", "?o", "xdg_toplevel", "",
                    "set_title", "s", ".", "",
                    "set_app_id", "s", ".", "",
                    "show_window_menu", "ouii", "wl_seat . . .", "",
                    "move", "ou", "wl_seat .", "",
                    "resize", "ouu", "wl_seat . .", "",
                    "set_max_size", "ii", ". .", "",
                    "set_min_size", "ii", ". .", "",
                    "set_maximized", "", "", "",
                    "unset_maximized", "", "", "",
                    "set_fullscreen", "?o", "wl_output", "",
                    "unset_fullscreen", "", "", "",
                    "set_minimized", "", "", ""),
            WlMessage.list(
                    "configure", "iia", ". . .", "",
                    "close", "", "", "",
                    "configure_bounds", "4ii", ". .", "",
                    "wm_capabilities", "5a", ".", ""));
    public static final int XDG_TOPLEVEL_DESTROY = 0, XDG_TOPLEVEL_SET_PARENT = 1, XDG_TOPLEVEL_SET_TITLE = 2,
            XDG_TOPLEVEL_SET_APP_ID = 3, XDG_TOPLEVEL_SHOW_WINDOW_MENU = 4, XDG_TOPLEVEL_MOVE = 5, XDG_TOPLEVEL_RESIZE = 6,
            XDG_TOPLEVEL_SET_MAX_SIZE = 7, XDG_TOPLEVEL_SET_MIN_SIZE = 8, XDG_TOPLEVEL_SET_MAXIMIZED = 9,
            XDG_TOPLEVEL_UNSET_MAXIMIZED = 10, XDG_TOPLEVEL_SET_FULLSCREEN = 11, XDG_TOPLEVEL_UNSET_FULLSCREEN = 12,
            XDG_TOPLEVEL_SET_MINIMIZED = 13;
    public static final int XDG_TOPLEVEL_EV_CONFIGURE = 0, XDG_TOPLEVEL_EV_CLOSE = 1, XDG_TOPLEVEL_EV_CONFIGURE_BOUNDS = 2,
            XDG_TOPLEVEL_EV_WM_CAPABILITIES = 3;
    public static final int XDG_TOPLEVEL_ERROR_INVALID_RESIZE_EDGE = 0, XDG_TOPLEVEL_ERROR_INVALID_PARENT = 1,
            XDG_TOPLEVEL_ERROR_INVALID_SIZE = 2;
    public static final int XDG_TOPLEVEL_RESIZE_EDGE_NONE = 0, XDG_TOPLEVEL_RESIZE_EDGE_TOP = 1,
            XDG_TOPLEVEL_RESIZE_EDGE_BOTTOM = 2, XDG_TOPLEVEL_RESIZE_EDGE_LEFT = 4, XDG_TOPLEVEL_RESIZE_EDGE_TOP_LEFT = 5,
            XDG_TOPLEVEL_RESIZE_EDGE_BOTTOM_LEFT = 6, XDG_TOPLEVEL_RESIZE_EDGE_RIGHT = 8, XDG_TOPLEVEL_RESIZE_EDGE_TOP_RIGHT = 9,
            XDG_TOPLEVEL_RESIZE_EDGE_BOTTOM_RIGHT = 10;
    public static final int XDG_TOPLEVEL_STATE_MAXIMIZED = 1, XDG_TOPLEVEL_STATE_FULLSCREEN = 2, XDG_TOPLEVEL_STATE_RESIZING = 3,
            XDG_TOPLEVEL_STATE_ACTIVATED = 4, XDG_TOPLEVEL_STATE_TILED_LEFT = 5, XDG_TOPLEVEL_STATE_TILED_RIGHT = 6,
            XDG_TOPLEVEL_STATE_TILED_TOP = 7, XDG_TOPLEVEL_STATE_TILED_BOTTOM = 8, XDG_TOPLEVEL_STATE_SUSPENDED = 9,
            XDG_TOPLEVEL_STATE_CONSTRAINED_LEFT = 10, XDG_TOPLEVEL_STATE_CONSTRAINED_RIGHT = 11,
            XDG_TOPLEVEL_STATE_CONSTRAINED_TOP = 12, XDG_TOPLEVEL_STATE_CONSTRAINED_BOTTOM = 13;
    public static final int XDG_TOPLEVEL_WM_CAPABILITIES_WINDOW_MENU = 1, XDG_TOPLEVEL_WM_CAPABILITIES_MAXIMIZE = 2,
            XDG_TOPLEVEL_WM_CAPABILITIES_FULLSCREEN = 3, XDG_TOPLEVEL_WM_CAPABILITIES_MINIMIZE = 4;

    // ---- xdg_popup（xdg-shell.xml）
    public static final WlInterface XDG_POPUP = new WlInterface("xdg_popup", 7,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "grab", "ou", "wl_seat .", "",
                    "reposition", "3ou", "xdg_positioner .", ""),
            WlMessage.list(
                    "configure", "iiii", ". . . .", "",
                    "popup_done", "", "", "",
                    "repositioned", "3u", ".", ""));
    public static final int XDG_POPUP_DESTROY = 0, XDG_POPUP_GRAB = 1, XDG_POPUP_REPOSITION = 2;
    public static final int XDG_POPUP_EV_CONFIGURE = 0, XDG_POPUP_EV_POPUP_DONE = 1, XDG_POPUP_EV_REPOSITIONED = 2;
    public static final int XDG_POPUP_ERROR_INVALID_GRAB = 0;

    // ---- zxdg_decoration_manager_v1（xdg-decoration-unstable-v1.xml）
    public static final WlInterface ZXDG_DECORATION_MANAGER_V1 = new WlInterface("zxdg_decoration_manager_v1", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "get_toplevel_decoration", "no", "zxdg_toplevel_decoration_v1 xdg_toplevel", ""),
            WlMessage.list());
    public static final int ZXDG_DECORATION_MANAGER_V1_DESTROY = 0, ZXDG_DECORATION_MANAGER_V1_GET_TOPLEVEL_DECORATION = 1;

    // ---- zxdg_toplevel_decoration_v1（xdg-decoration-unstable-v1.xml）
    public static final WlInterface ZXDG_TOPLEVEL_DECORATION_V1 = new WlInterface("zxdg_toplevel_decoration_v1", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "set_mode", "u", ".", "",
                    "unset_mode", "", "", ""),
            WlMessage.list(
                    "configure", "u", ".", ""));
    public static final int ZXDG_TOPLEVEL_DECORATION_V1_DESTROY = 0, ZXDG_TOPLEVEL_DECORATION_V1_SET_MODE = 1,
            ZXDG_TOPLEVEL_DECORATION_V1_UNSET_MODE = 2;
    public static final int ZXDG_TOPLEVEL_DECORATION_V1_EV_CONFIGURE = 0;
    public static final int ZXDG_TOPLEVEL_DECORATION_V1_ERROR_UNCONFIGURED_BUFFER = 0,
            ZXDG_TOPLEVEL_DECORATION_V1_ERROR_ALREADY_CONSTRUCTED = 1, ZXDG_TOPLEVEL_DECORATION_V1_ERROR_ORPHANED = 2,
            ZXDG_TOPLEVEL_DECORATION_V1_ERROR_INVALID_MODE = 3;
    public static final int ZXDG_TOPLEVEL_DECORATION_V1_MODE_CLIENT_SIDE = 1, ZXDG_TOPLEVEL_DECORATION_V1_MODE_SERVER_SIDE = 2;

    // ---- wp_viewporter（viewporter.xml）
    public static final WlInterface WP_VIEWPORTER = new WlInterface("wp_viewporter", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "get_viewport", "no", "wp_viewport wl_surface", ""),
            WlMessage.list());
    public static final int WP_VIEWPORTER_DESTROY = 0, WP_VIEWPORTER_GET_VIEWPORT = 1;
    public static final int WP_VIEWPORTER_ERROR_VIEWPORT_EXISTS = 0;

    // ---- wp_viewport（viewporter.xml）
    public static final WlInterface WP_VIEWPORT = new WlInterface("wp_viewport", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "set_source", "ffff", ". . . .", "",
                    "set_destination", "ii", ". .", ""),
            WlMessage.list());
    public static final int WP_VIEWPORT_DESTROY = 0, WP_VIEWPORT_SET_SOURCE = 1, WP_VIEWPORT_SET_DESTINATION = 2;
    public static final int WP_VIEWPORT_ERROR_BAD_VALUE = 0, WP_VIEWPORT_ERROR_BAD_SIZE = 1, WP_VIEWPORT_ERROR_OUT_OF_BUFFER = 2,
            WP_VIEWPORT_ERROR_NO_SURFACE = 3;

    // ---- wp_fractional_scale_manager_v1（fractional-scale-v1.xml）
    public static final WlInterface WP_FRACTIONAL_SCALE_MANAGER_V1 = new WlInterface("wp_fractional_scale_manager_v1", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "get_fractional_scale", "no", "wp_fractional_scale_v1 wl_surface", ""),
            WlMessage.list());
    public static final int WP_FRACTIONAL_SCALE_MANAGER_V1_DESTROY = 0, WP_FRACTIONAL_SCALE_MANAGER_V1_GET_FRACTIONAL_SCALE = 1;
    public static final int WP_FRACTIONAL_SCALE_MANAGER_V1_ERROR_FRACTIONAL_SCALE_EXISTS = 0;

    // ---- wp_fractional_scale_v1（fractional-scale-v1.xml）
    public static final WlInterface WP_FRACTIONAL_SCALE_V1 = new WlInterface("wp_fractional_scale_v1", 1,
            WlMessage.list(
                    "destroy", "", "", "d"),
            WlMessage.list(
                    "preferred_scale", "u", ".", ""));
    public static final int WP_FRACTIONAL_SCALE_V1_DESTROY = 0;
    public static final int WP_FRACTIONAL_SCALE_V1_EV_PREFERRED_SCALE = 0;

    // ---- wp_cursor_shape_manager_v1（cursor-shape-v1.xml）
    public static final WlInterface WP_CURSOR_SHAPE_MANAGER_V1 = new WlInterface("wp_cursor_shape_manager_v1", 2,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "get_pointer", "no", "wp_cursor_shape_device_v1 wl_pointer", "",
                    "get_tablet_tool_v2", "no", "wp_cursor_shape_device_v1 .", ""),
            WlMessage.list());
    public static final int WP_CURSOR_SHAPE_MANAGER_V1_DESTROY = 0, WP_CURSOR_SHAPE_MANAGER_V1_GET_POINTER = 1,
            WP_CURSOR_SHAPE_MANAGER_V1_GET_TABLET_TOOL_V2 = 2;

    // ---- wp_cursor_shape_device_v1（cursor-shape-v1.xml）
    public static final WlInterface WP_CURSOR_SHAPE_DEVICE_V1 = new WlInterface("wp_cursor_shape_device_v1", 2,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "set_shape", "uu", ". .", ""),
            WlMessage.list());
    public static final int WP_CURSOR_SHAPE_DEVICE_V1_DESTROY = 0, WP_CURSOR_SHAPE_DEVICE_V1_SET_SHAPE = 1;
    public static final int WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_DEFAULT = 1, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_CONTEXT_MENU = 2,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_HELP = 3, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_POINTER = 4,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_PROGRESS = 5, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_WAIT = 6,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_CELL = 7, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_CROSSHAIR = 8,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_TEXT = 9, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_VERTICAL_TEXT = 10,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ALIAS = 11, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_COPY = 12,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_MOVE = 13, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NO_DROP = 14,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NOT_ALLOWED = 15, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_GRAB = 16,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_GRABBING = 17, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_E_RESIZE = 18,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_N_RESIZE = 19, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NE_RESIZE = 20,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NW_RESIZE = 21, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_S_RESIZE = 22,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_SE_RESIZE = 23, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_SW_RESIZE = 24,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_W_RESIZE = 25, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_EW_RESIZE = 26,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NS_RESIZE = 27, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NESW_RESIZE = 28,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NWSE_RESIZE = 29, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_COL_RESIZE = 30,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ROW_RESIZE = 31, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ALL_SCROLL = 32,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ZOOM_IN = 33, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ZOOM_OUT = 34,
            WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_DND_ASK = 35, WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ALL_RESIZE = 36;
    public static final int WP_CURSOR_SHAPE_DEVICE_V1_ERROR_INVALID_SHAPE = 1;

    // ---- zwp_text_input_manager_v3（text-input-unstable-v3.xml）
    public static final WlInterface ZWP_TEXT_INPUT_MANAGER_V3 = new WlInterface("zwp_text_input_manager_v3", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "get_text_input", "no", "zwp_text_input_v3 wl_seat", ""),
            WlMessage.list());
    public static final int ZWP_TEXT_INPUT_MANAGER_V3_DESTROY = 0, ZWP_TEXT_INPUT_MANAGER_V3_GET_TEXT_INPUT = 1;

    // ---- zwp_text_input_v3（text-input-unstable-v3.xml）
    public static final WlInterface ZWP_TEXT_INPUT_V3 = new WlInterface("zwp_text_input_v3", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "enable", "", "", "",
                    "disable", "", "", "",
                    "set_surrounding_text", "sii", ". . .", "",
                    "set_text_change_cause", "u", ".", "",
                    "set_content_type", "uu", ". .", "",
                    "set_cursor_rectangle", "iiii", ". . . .", "",
                    "commit", "", "", ""),
            WlMessage.list(
                    "enter", "o", "wl_surface", "",
                    "leave", "o", "wl_surface", "",
                    "preedit_string", "?sii", ". . .", "",
                    "commit_string", "?s", ".", "",
                    "delete_surrounding_text", "uu", ". .", "",
                    "done", "u", ".", ""));
    public static final int ZWP_TEXT_INPUT_V3_DESTROY = 0, ZWP_TEXT_INPUT_V3_ENABLE = 1, ZWP_TEXT_INPUT_V3_DISABLE = 2,
            ZWP_TEXT_INPUT_V3_SET_SURROUNDING_TEXT = 3, ZWP_TEXT_INPUT_V3_SET_TEXT_CHANGE_CAUSE = 4,
            ZWP_TEXT_INPUT_V3_SET_CONTENT_TYPE = 5, ZWP_TEXT_INPUT_V3_SET_CURSOR_RECTANGLE = 6, ZWP_TEXT_INPUT_V3_COMMIT = 7;
    public static final int ZWP_TEXT_INPUT_V3_EV_ENTER = 0, ZWP_TEXT_INPUT_V3_EV_LEAVE = 1,
            ZWP_TEXT_INPUT_V3_EV_PREEDIT_STRING = 2, ZWP_TEXT_INPUT_V3_EV_COMMIT_STRING = 3,
            ZWP_TEXT_INPUT_V3_EV_DELETE_SURROUNDING_TEXT = 4, ZWP_TEXT_INPUT_V3_EV_DONE = 5;
    public static final int ZWP_TEXT_INPUT_V3_CHANGE_CAUSE_INPUT_METHOD = 0, ZWP_TEXT_INPUT_V3_CHANGE_CAUSE_OTHER = 1;
    public static final int ZWP_TEXT_INPUT_V3_CONTENT_HINT_NONE = 0, ZWP_TEXT_INPUT_V3_CONTENT_HINT_COMPLETION = 1,
            ZWP_TEXT_INPUT_V3_CONTENT_HINT_SPELLCHECK = 2, ZWP_TEXT_INPUT_V3_CONTENT_HINT_AUTO_CAPITALIZATION = 4,
            ZWP_TEXT_INPUT_V3_CONTENT_HINT_LOWERCASE = 8, ZWP_TEXT_INPUT_V3_CONTENT_HINT_UPPERCASE = 16,
            ZWP_TEXT_INPUT_V3_CONTENT_HINT_TITLECASE = 32, ZWP_TEXT_INPUT_V3_CONTENT_HINT_HIDDEN_TEXT = 64,
            ZWP_TEXT_INPUT_V3_CONTENT_HINT_SENSITIVE_DATA = 128, ZWP_TEXT_INPUT_V3_CONTENT_HINT_LATIN = 256,
            ZWP_TEXT_INPUT_V3_CONTENT_HINT_MULTILINE = 512;
    public static final int ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_NORMAL = 0, ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_ALPHA = 1,
            ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_DIGITS = 2, ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_NUMBER = 3,
            ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_PHONE = 4, ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_URL = 5,
            ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_EMAIL = 6, ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_NAME = 7,
            ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_PASSWORD = 8, ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_PIN = 9,
            ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_DATE = 10, ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_TIME = 11,
            ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_DATETIME = 12, ZWP_TEXT_INPUT_V3_CONTENT_PURPOSE_TERMINAL = 13;

    // ---- zwp_relative_pointer_manager_v1（relative-pointer-unstable-v1.xml）
    public static final WlInterface ZWP_RELATIVE_POINTER_MANAGER_V1 = new WlInterface("zwp_relative_pointer_manager_v1", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "get_relative_pointer", "no", "zwp_relative_pointer_v1 wl_pointer", ""),
            WlMessage.list());
    public static final int ZWP_RELATIVE_POINTER_MANAGER_V1_DESTROY = 0, ZWP_RELATIVE_POINTER_MANAGER_V1_GET_RELATIVE_POINTER = 1;

    // ---- zwp_relative_pointer_v1（relative-pointer-unstable-v1.xml）
    public static final WlInterface ZWP_RELATIVE_POINTER_V1 = new WlInterface("zwp_relative_pointer_v1", 1,
            WlMessage.list(
                    "destroy", "", "", "d"),
            WlMessage.list(
                    "relative_motion", "uuffff", ". . . . . .", ""));
    public static final int ZWP_RELATIVE_POINTER_V1_DESTROY = 0;
    public static final int ZWP_RELATIVE_POINTER_V1_EV_RELATIVE_MOTION = 0;

    // ---- zwp_pointer_constraints_v1（pointer-constraints-unstable-v1.xml）
    public static final WlInterface ZWP_POINTER_CONSTRAINTS_V1 = new WlInterface("zwp_pointer_constraints_v1", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "lock_pointer", "noo?ou", "zwp_locked_pointer_v1 wl_surface wl_pointer wl_region .", "",
                    "confine_pointer", "noo?ou", "zwp_confined_pointer_v1 wl_surface wl_pointer wl_region .", ""),
            WlMessage.list());
    public static final int ZWP_POINTER_CONSTRAINTS_V1_DESTROY = 0, ZWP_POINTER_CONSTRAINTS_V1_LOCK_POINTER = 1,
            ZWP_POINTER_CONSTRAINTS_V1_CONFINE_POINTER = 2;
    public static final int ZWP_POINTER_CONSTRAINTS_V1_ERROR_ALREADY_CONSTRAINED = 1;
    public static final int ZWP_POINTER_CONSTRAINTS_V1_LIFETIME_ONESHOT = 1, ZWP_POINTER_CONSTRAINTS_V1_LIFETIME_PERSISTENT = 2;

    // ---- zwp_locked_pointer_v1（pointer-constraints-unstable-v1.xml）
    public static final WlInterface ZWP_LOCKED_POINTER_V1 = new WlInterface("zwp_locked_pointer_v1", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "set_cursor_position_hint", "ff", ". .", "",
                    "set_region", "?o", "wl_region", ""),
            WlMessage.list(
                    "locked", "", "", "",
                    "unlocked", "", "", ""));
    public static final int ZWP_LOCKED_POINTER_V1_DESTROY = 0, ZWP_LOCKED_POINTER_V1_SET_CURSOR_POSITION_HINT = 1,
            ZWP_LOCKED_POINTER_V1_SET_REGION = 2;
    public static final int ZWP_LOCKED_POINTER_V1_EV_LOCKED = 0, ZWP_LOCKED_POINTER_V1_EV_UNLOCKED = 1;

    // ---- zwp_confined_pointer_v1（pointer-constraints-unstable-v1.xml）
    public static final WlInterface ZWP_CONFINED_POINTER_V1 = new WlInterface("zwp_confined_pointer_v1", 1,
            WlMessage.list(
                    "destroy", "", "", "d",
                    "set_region", "?o", "wl_region", ""),
            WlMessage.list(
                    "confined", "", "", "",
                    "unconfined", "", "", ""));
    public static final int ZWP_CONFINED_POINTER_V1_DESTROY = 0, ZWP_CONFINED_POINTER_V1_SET_REGION = 1;
    public static final int ZWP_CONFINED_POINTER_V1_EV_CONFINED = 0, ZWP_CONFINED_POINTER_V1_EV_UNCONFINED = 1;

    /** 生成した interface の全て（{@link WlInterfaces} が native の表を作る）。 */
    public static final List<WlInterface> ALL = List.of(
            WL_DISPLAY, WL_REGISTRY, WL_CALLBACK, WL_COMPOSITOR,
            WL_SHM_POOL, WL_SHM, WL_BUFFER, WL_DATA_OFFER,
            WL_DATA_SOURCE, WL_DATA_DEVICE, WL_DATA_DEVICE_MANAGER, WL_SURFACE,
            WL_SEAT, WL_POINTER, WL_KEYBOARD, WL_OUTPUT,
            WL_REGION, WL_SUBCOMPOSITOR, WL_SUBSURFACE, XDG_WM_BASE,
            XDG_POSITIONER, XDG_SURFACE, XDG_TOPLEVEL, XDG_POPUP,
            ZXDG_DECORATION_MANAGER_V1, ZXDG_TOPLEVEL_DECORATION_V1, WP_VIEWPORTER, WP_VIEWPORT,
            WP_FRACTIONAL_SCALE_MANAGER_V1, WP_FRACTIONAL_SCALE_V1, WP_CURSOR_SHAPE_MANAGER_V1, WP_CURSOR_SHAPE_DEVICE_V1,
            ZWP_TEXT_INPUT_MANAGER_V3, ZWP_TEXT_INPUT_V3, ZWP_RELATIVE_POINTER_MANAGER_V1, ZWP_RELATIVE_POINTER_V1,
            ZWP_POINTER_CONSTRAINTS_V1, ZWP_LOCKED_POINTER_V1, ZWP_CONFINED_POINTER_V1);
}
