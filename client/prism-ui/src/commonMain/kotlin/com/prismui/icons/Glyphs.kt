package com.prismui.icons

import kotlin.math.PI

object Glyphs {
    val ArrowBack = Glyph(
        shapes = listOf(
            GlyphPolyline(listOf(GlyphVertex(5f, 12f), GlyphVertex(19f, 12f)), role = GlyphRole.Line),
            GlyphPolyline(
                listOf(GlyphVertex(11.5f, 5.5f), GlyphVertex(5f, 12f, 0.4f), GlyphVertex(11.5f, 18.5f)),
                role = GlyphRole.Line,
            ),
        ),
        matchTextDirection = true,
    )

    val ChevronBack = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(GlyphVertex(15.25f, 5.5f), GlyphVertex(8.75f, 12f, 0.4f), GlyphVertex(15.25f, 18.5f)),
                role = GlyphRole.Line,
            ),
        ),
        matchTextDirection = true,
    )

    val ChevronForward = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(GlyphVertex(8.75f, 5.5f), GlyphVertex(15.25f, 12f, 0.4f), GlyphVertex(8.75f, 18.5f)),
                role = GlyphRole.Line,
            ),
        ),
        matchTextDirection = true,
    )

    val ChevronDown = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(GlyphVertex(5.5f, 8.75f), GlyphVertex(12f, 15.25f, 0.4f), GlyphVertex(18.5f, 8.75f)),
                role = GlyphRole.Line,
            ),
        ),
    )

    val Picker = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(GlyphVertex(7.5f, 9.5f), GlyphVertex(12f, 5f, 0.4f), GlyphVertex(16.5f, 9.5f)),
                role = GlyphRole.Line,
            ),
            GlyphPolyline(
                listOf(GlyphVertex(7.5f, 14.5f), GlyphVertex(12f, 19f, 0.4f), GlyphVertex(16.5f, 14.5f)),
                role = GlyphRole.Line,
            ),
        ),
    )

    val Close = Glyph(
        shapes = listOf(
            GlyphPolyline(listOf(GlyphVertex(6f, 6f), GlyphVertex(18f, 18f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(18f, 6f), GlyphVertex(6f, 18f)), role = GlyphRole.Line),
        ),
    )

    val ClearField = Glyph(
        shapes = listOf(
            GlyphCircle(12f, 12f, 8.8f),
            GlyphPolyline(listOf(GlyphVertex(9.3f, 9.3f), GlyphVertex(14.7f, 14.7f)), role = GlyphRole.Detail),
            GlyphPolyline(listOf(GlyphVertex(14.7f, 9.3f), GlyphVertex(9.3f, 14.7f)), role = GlyphRole.Detail),
        ),
    )

    val Check = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(GlyphVertex(4.8f, 12.5f), GlyphVertex(9.6f, 17.3f), GlyphVertex(19.4f, 6.7f)),
                role = GlyphRole.Line,
            ),
        ),
    )

    val CheckCircle = Glyph(
        shapes = listOf(
            GlyphCircle(12f, 12f, 8.8f),
            GlyphPolyline(
                listOf(GlyphVertex(8.3f, 12.3f), GlyphVertex(10.8f, 14.8f), GlyphVertex(15.8f, 9.4f)),
                role = GlyphRole.Detail,
            ),
        ),
    )

    val Add = Glyph(
        shapes = listOf(
            GlyphPolyline(listOf(GlyphVertex(12f, 5f), GlyphVertex(12f, 19f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(5f, 12f), GlyphVertex(19f, 12f)), role = GlyphRole.Line),
        ),
    )

    val Minus = Glyph(
        shapes = listOf(
            GlyphPolyline(listOf(GlyphVertex(5f, 12f), GlyphVertex(19f, 12f)), role = GlyphRole.Line),
        ),
    )

    val More = Glyph(
        shapes = listOf(
            GlyphCircle(12f, 4.2f, 1.65f, role = GlyphRole.Line, solid = true),
            GlyphCircle(12f, 12f, 1.65f, role = GlyphRole.Line, solid = true),
            GlyphCircle(12f, 19.8f, 1.65f, role = GlyphRole.Line, solid = true),
        ),
    )

    val Search = Glyph(
        shapes = listOf(
            GlyphCircle(10.3f, 10.3f, 6.9f, role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(15.18f, 15.18f), GlyphVertex(20.6f, 20.6f)), role = GlyphRole.Line),
        ),
    )

    val Sort = Glyph(
        shapes = listOf(
            GlyphPolyline(listOf(GlyphVertex(4f, 7f), GlyphVertex(20f, 7f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(4f, 12f), GlyphVertex(15f, 12f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(4f, 17f), GlyphVertex(10f, 17f)), role = GlyphRole.Line),
        ),
        matchTextDirection = true,
    )

    val Filter = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(
                    GlyphVertex(4f, 5.5f, 1f),
                    GlyphVertex(20f, 5.5f, 1f),
                    GlyphVertex(14f, 12.5f, 1f),
                    GlyphVertex(14f, 18.8f, 0.8f),
                    GlyphVertex(10f, 17.2f, 0.8f),
                    GlyphVertex(10f, 12.5f, 1f),
                ),
                closed = true,
            ),
        ),
    )

    val Info = Glyph(
        shapes = listOf(
            GlyphCircle(12f, 12f, 8.8f),
            GlyphCircle(12f, 8.2f, 1.1f, role = GlyphRole.Detail, solid = true),
            GlyphPolyline(listOf(GlyphVertex(12f, 11.4f), GlyphVertex(12f, 16.4f)), role = GlyphRole.Detail),
        ),
    )

    val Warning = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(GlyphVertex(12f, 3.6f, 2.2f), GlyphVertex(20.6f, 19.2f, 2.2f), GlyphVertex(3.4f, 19.2f, 2.2f)),
                closed = true,
            ),
            GlyphPolyline(listOf(GlyphVertex(12f, 9.2f), GlyphVertex(12f, 13.4f)), role = GlyphRole.Detail),
            GlyphCircle(12f, 16.4f, 1.0f, role = GlyphRole.Detail, solid = true),
        ),
    )

    val Error = Glyph(
        shapes = listOf(
            GlyphCircle(12f, 12f, 8.8f),
            GlyphPolyline(listOf(GlyphVertex(12f, 7.8f), GlyphVertex(12f, 13.0f)), role = GlyphRole.Detail),
            GlyphCircle(12f, 16.1f, 1.05f, role = GlyphRole.Detail, solid = true),
        ),
    )

    val Refresh = Glyph(
        shapes = listOf(
            GlyphArc(12f, 12f, 7.6f, (-PI * 0.72).toFloat(), (PI * 1.55).toFloat(), role = GlyphRole.Line),
            GlyphPolyline(
                listOf(GlyphVertex(16.8f, 4.2f), GlyphVertex(19.6f, 7.4f, 0.4f), GlyphVertex(15.6f, 8.6f)),
                role = GlyphRole.Line,
            ),
        ),
    )

    val Edit = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(
                    GlyphVertex(15.8f, 4.2f, 1.2f),
                    GlyphVertex(19.8f, 8.2f, 1.2f),
                    GlyphVertex(9.4f, 18.6f, 0.8f),
                    GlyphVertex(4.5f, 19.5f, 0.5f),
                    GlyphVertex(5.4f, 14.6f, 0.8f),
                ),
                closed = true,
            ),
        ),
    )

    val Trash = Glyph(
        shapes = listOf(
            GlyphPolyline(listOf(GlyphVertex(4.5f, 6.8f), GlyphVertex(19.5f, 6.8f)), role = GlyphRole.Line),
            GlyphPolyline(
                listOf(GlyphVertex(9.2f, 6.8f), GlyphVertex(9.2f, 4.4f, 1f), GlyphVertex(14.8f, 4.4f, 1f), GlyphVertex(14.8f, 6.8f)),
                role = GlyphRole.Line,
            ),
            GlyphPolyline(
                listOf(
                    GlyphVertex(6.5f, 6.8f),
                    GlyphVertex(17.5f, 6.8f),
                    GlyphVertex(16.7f, 19.8f, 2f),
                    GlyphVertex(7.3f, 19.8f, 2f),
                ),
                closed = true,
            ),
            GlyphPolyline(listOf(GlyphVertex(10.2f, 10.6f), GlyphVertex(10.2f, 16.2f)), role = GlyphRole.Detail),
            GlyphPolyline(listOf(GlyphVertex(13.8f, 10.6f), GlyphVertex(13.8f, 16.2f)), role = GlyphRole.Detail),
        ),
    )

    val Camera = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(
                    GlyphVertex(3.5f, 7.6f, 2.2f),
                    GlyphVertex(7.8f, 7.6f),
                    GlyphVertex(9.2f, 5.2f, 1.1f),
                    GlyphVertex(14.8f, 5.2f, 1.1f),
                    GlyphVertex(16.2f, 7.6f),
                    GlyphVertex(20.5f, 7.6f, 2.2f),
                    GlyphVertex(20.5f, 18.8f, 2.2f),
                    GlyphVertex(3.5f, 18.8f, 2.2f),
                ),
                closed = true,
            ),
            GlyphCircle(12f, 13.1f, 3.2f, role = GlyphRole.Detail),
        ),
    )

    val Image = Glyph(
        shapes = listOf(
            GlyphBox(3.5f, 4.5f, 20.5f, 19.5f, 2.6f),
            GlyphCircle(8.6f, 9.2f, 1.5f, role = GlyphRole.Detail, solid = true),
            GlyphPolyline(
                listOf(
                    GlyphVertex(5.2f, 17.5f),
                    GlyphVertex(10.5f, 12.6f, 0.8f),
                    GlyphVertex(14.0f, 15.6f, 0.8f),
                    GlyphVertex(16.8f, 13.2f, 0.8f),
                    GlyphVertex(19.0f, 16.5f),
                ),
                role = GlyphRole.Detail,
            ),
        ),
    )

    val Sparkles = Glyph(
        shapes = listOf(
            GlyphPath("M12 3.2 C12.4 8.2 15.8 11.6 20.8 12 C15.8 12.4 12.4 15.8 12 20.8 C11.6 15.8 8.2 12.4 3.2 12 C8.2 11.6 11.6 8.2 12 3.2 Z"),
            GlyphCircle(18.6f, 5.6f, 1.1f, role = GlyphRole.Line, solid = true),
        ),
    )

    val Grid = Glyph(
        shapes = listOf(
            GlyphBox(3.6f, 3.6f, 10.6f, 10.6f, 2.1f),
            GlyphBox(13.4f, 3.6f, 20.4f, 10.6f, 2.1f),
            GlyphBox(3.6f, 13.4f, 10.6f, 20.4f, 2.1f),
            GlyphBox(13.4f, 13.4f, 20.4f, 20.4f, 2.1f),
        ),
    )

    val Heart = Glyph(
        shapes = listOf(
            GlyphPath("M12 19.6 C12 19.6 4.2 14.8 4.2 9.2 C4.2 6.5 6.3 4.6 8.8 4.6 C10.4 4.6 11.5 5.4 12 6.6 C12.5 5.4 13.6 4.6 15.2 4.6 C17.7 4.6 19.8 6.5 19.8 9.2 C19.8 14.8 12 19.6 12 19.6 Z"),
        ),
    )

    val Person = Glyph(
        shapes = listOf(
            GlyphCircle(12f, 8.2f, 3.6f),
            GlyphPath("M4.8 19.8 C5.6 15.8 8.4 14.2 12 14.2 C15.6 14.2 18.4 15.8 19.2 19.8 Z"),
        ),
    )

    val Settings = Glyph(
        shapes = listOf(
            GlyphCircle(12f, 12f, 7.2f),
            GlyphCircle(12f, 12f, 2.8f, role = GlyphRole.Detail),
            GlyphPolyline(listOf(GlyphVertex(12f, 2.8f), GlyphVertex(12f, 4.4f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(12f, 19.6f), GlyphVertex(12f, 21.2f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(2.8f, 12f), GlyphVertex(4.4f, 12f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(19.6f, 12f), GlyphVertex(21.2f, 12f)), role = GlyphRole.Line),
        ),
    )

    val Calendar = Glyph(
        shapes = listOf(
            GlyphBox(3.8f, 5.4f, 20.2f, 19.8f, 2.6f),
            GlyphPolyline(listOf(GlyphVertex(8f, 3.5f), GlyphVertex(8f, 6.4f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(16f, 3.5f), GlyphVertex(16f, 6.4f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(GlyphVertex(5.8f, 10.2f), GlyphVertex(18.2f, 10.2f)), role = GlyphRole.Detail),
        ),
    )

    val Tag = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(
                    GlyphVertex(4.2f, 4.2f, 1.8f),
                    GlyphVertex(11.6f, 4.2f, 1.6f),
                    GlyphVertex(19.8f, 12.4f, 1.8f),
                    GlyphVertex(12.4f, 19.8f, 1.8f),
                    GlyphVertex(4.2f, 11.6f, 1.6f),
                ),
                closed = true,
            ),
            GlyphCircle(8.6f, 8.6f, 1.3f, role = GlyphRole.Detail, solid = true),
        ),
    )

    val Archive = Glyph(
        shapes = listOf(
            GlyphBox(3.4f, 4.4f, 20.6f, 8.8f, 1.8f),
            GlyphBox(4.8f, 8.8f, 19.2f, 19.6f, 2.2f),
            GlyphPolyline(listOf(GlyphVertex(9.8f, 13.0f), GlyphVertex(14.2f, 13.0f)), role = GlyphRole.Detail),
        ),
    )

    val Cloud = Glyph(
        shapes = listOf(
            GlyphPath("M7.5 18.6 H17.2 C19.5 18.6 21 16.9 21 14.8 C21 12.8 19.6 11.2 17.6 11 C17.1 7.8 14.4 5.6 11.2 5.6 C7.7 5.6 5.1 8.2 5.1 11.5 C3.7 12.1 3 13.4 3 14.9 C3 17 4.9 18.6 7.5 18.6 Z"),
        ),
    )

    val Palette = Glyph(
        shapes = listOf(
            GlyphCircle(12f, 12f, 8.6f),
            GlyphCircle(9f, 9.2f, 1.2f, role = GlyphRole.Detail, solid = true),
            GlyphCircle(14.4f, 8.8f, 1.2f, role = GlyphRole.Detail, solid = true),
            GlyphCircle(8.4f, 13.8f, 1.2f, role = GlyphRole.Detail, solid = true),
            GlyphCircle(14.8f, 14.6f, 1.6f, role = GlyphRole.Detail, solid = true),
        ),
    )

    val Link = Glyph(
        shapes = listOf(
            GlyphPath("M9.8 14.2 L14.2 9.8", role = GlyphRole.Line),
            GlyphPath("M8.4 10.6 L6.4 12.6 C4.7 14.3 4.7 17.0 6.4 18.6 C8.1 20.3 10.8 20.3 12.4 18.6 L14.4 16.6", role = GlyphRole.Line),
            GlyphPath("M15.6 13.4 L17.6 11.4 C19.3 9.7 19.3 7.0 17.6 5.4 C15.9 3.7 13.2 3.7 11.6 5.4 L9.6 7.4", role = GlyphRole.Line),
        ),
    )

    val Cube = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(
                    GlyphVertex(12f, 3.6f, 1.5f),
                    GlyphVertex(19.6f, 7.8f, 1.5f),
                    GlyphVertex(19.6f, 16.2f, 1.5f),
                    GlyphVertex(12f, 20.4f, 1.5f),
                    GlyphVertex(4.4f, 16.2f, 1.5f),
                    GlyphVertex(4.4f, 7.8f, 1.5f),
                ),
                closed = true,
            ),
            GlyphPolyline(listOf(GlyphVertex(4.8f, 8.1f), GlyphVertex(12f, 12f), GlyphVertex(19.2f, 8.1f)), role = GlyphRole.Detail),
            GlyphPolyline(listOf(GlyphVertex(12f, 12f), GlyphVertex(12f, 20f)), role = GlyphRole.Detail),
        ),
    )

    val Copy = Glyph(
        shapes = listOf(
            GlyphBox(8.5f, 7.5f, 20.5f, 21f, 2.5f),
            GlyphPolyline(
                listOf(GlyphVertex(4f, 16.5f), GlyphVertex(4f, 3f, 2.5f), GlyphVertex(16f, 3f)),
                role = GlyphRole.Line,
            ),
        ),
    )

    val DataUsage = Glyph(
        shapes = listOf(
            // 270° 主扇区（中心 11.2, 12.8，半径 7.8）
            GlyphPath(
                "M11.2 12.8 L19.0 12.8 C19.0 17.11 15.51 20.6 11.2 20.6 " +
                    "C6.89 20.6 3.4 17.11 3.4 12.8 C3.4 8.49 6.89 5.0 11.2 5.0 Z",
            ),
            // 右上独立 90° 小扇区（中心 14.0, 10.0，半径 6.6）
            GlyphPath(
                "M14.0 10.0 L14.0 3.4 C17.65 3.4 20.6 6.35 20.6 10.0 Z",
            ),
        ),
    )

    val Smartphone = Glyph(
        shapes = listOf(
            GlyphBox(6.4f, 3.0f, 17.6f, 21.0f, 2.6f),
            GlyphPolyline(
                listOf(GlyphVertex(10.0f, 18.0f), GlyphVertex(14.0f, 18.0f)),
                role = GlyphRole.Detail,
            ),
        ),
    )

    val Tablet = Glyph(
        shapes = listOf(
            GlyphBox(4.4f, 3.4f, 19.6f, 20.6f, 2.6f),
            GlyphCircle(12.0f, 17.8f, 1.0f, role = GlyphRole.Detail, solid = true),
        ),
    )

    val Laptop = Glyph(
        shapes = listOf(
            GlyphBox(4.4f, 4.8f, 19.6f, 16.2f, 2.0f),
            GlyphPolyline(
                listOf(GlyphVertex(2.6f, 19.0f), GlyphVertex(21.4f, 19.0f)),
                role = GlyphRole.Line,
            ),
        ),
    )

    val Monitor = Glyph(
        shapes = listOf(
            GlyphBox(3.4f, 4.2f, 20.6f, 16.0f, 2.2f),
            GlyphPolyline(
                listOf(GlyphVertex(12.0f, 16.0f), GlyphVertex(12.0f, 19.8f)),
                role = GlyphRole.Line,
            ),
            GlyphPolyline(
                listOf(GlyphVertex(8.2f, 19.8f), GlyphVertex(15.8f, 19.8f)),
                role = GlyphRole.Line,
            ),
        ),
    )

    val Headphones = Glyph(
        shapes = listOf(
            GlyphArc(12.0f, 12.2f, 7.8f, (-PI).toFloat(), PI.toFloat(), role = GlyphRole.Line),
            GlyphBox(3.6f, 12.2f, 7.6f, 19.4f, 1.8f),
            GlyphBox(16.4f, 12.2f, 20.4f, 19.4f, 1.8f),
        ),
    )

    val Keyboard = Glyph(
        shapes = listOf(
            GlyphBox(3.0f, 6.2f, 21.0f, 17.8f, 2.4f),
            GlyphCircle(7.2f, 10.2f, 0.9f, role = GlyphRole.Detail, solid = true),
            GlyphCircle(12.0f, 10.2f, 0.9f, role = GlyphRole.Detail, solid = true),
            GlyphCircle(16.8f, 10.2f, 0.9f, role = GlyphRole.Detail, solid = true),
            GlyphPolyline(
                listOf(GlyphVertex(7.6f, 14.4f), GlyphVertex(16.4f, 14.4f)),
                role = GlyphRole.Detail,
            ),
        ),
    )

    val Watch = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(
                    GlyphVertex(9.0f, 6.4f),
                    GlyphVertex(9.6f, 3.0f, 0.8f),
                    GlyphVertex(14.4f, 3.0f, 0.8f),
                    GlyphVertex(15.0f, 6.4f),
                ),
                role = GlyphRole.Line,
            ),
            GlyphPolyline(
                listOf(
                    GlyphVertex(9.0f, 17.6f),
                    GlyphVertex(9.6f, 21.0f, 0.8f),
                    GlyphVertex(14.4f, 21.0f, 0.8f),
                    GlyphVertex(15.0f, 17.6f),
                ),
                role = GlyphRole.Line,
            ),
            GlyphBox(6.8f, 6.4f, 17.2f, 17.6f, 3.0f),
            GlyphPolyline(
                listOf(
                    GlyphVertex(12.0f, 9.6f),
                    GlyphVertex(12.0f, 12.2f),
                    GlyphVertex(14.0f, 13.4f),
                ),
                role = GlyphRole.Detail,
            ),
        ),
    )

    val Gamepad = Glyph(
        shapes = listOf(
            GlyphBox(3.2f, 6.6f, 20.8f, 17.4f, 4.6f),
            GlyphPolyline(
                listOf(GlyphVertex(6.6f, 12.0f), GlyphVertex(10.2f, 12.0f)),
                role = GlyphRole.Detail,
            ),
            GlyphPolyline(
                listOf(GlyphVertex(8.4f, 10.2f), GlyphVertex(8.4f, 13.8f)),
                role = GlyphRole.Detail,
            ),
            GlyphCircle(15.0f, 13.2f, 1.0f, role = GlyphRole.Detail, solid = true),
            GlyphCircle(17.4f, 10.8f, 1.0f, role = GlyphRole.Detail, solid = true),
        ),
    )

    val Appliance = Glyph(
        shapes = listOf(
            GlyphBox(4.4f, 3.4f, 19.6f, 20.6f, 2.6f),
            GlyphPolyline(
                listOf(GlyphVertex(4.8f, 8.2f), GlyphVertex(19.2f, 8.2f)),
                role = GlyphRole.Detail,
            ),
            GlyphCircle(16.2f, 5.8f, 0.9f, role = GlyphRole.Detail, solid = true),
            GlyphCircle(12.0f, 14.4f, 3.6f, role = GlyphRole.Detail),
        ),
    )

    val Bag = Glyph(
        shapes = listOf(
            GlyphPolyline(
                listOf(
                    GlyphVertex(8.6f, 8.2f),
                    GlyphVertex(8.6f, 5.4f, 2.4f),
                    GlyphVertex(15.4f, 5.4f, 2.4f),
                    GlyphVertex(15.4f, 8.2f),
                ),
                role = GlyphRole.Line,
            ),
            GlyphPolyline(
                listOf(
                    GlyphVertex(4.8f, 8.2f, 1.8f),
                    GlyphVertex(19.2f, 8.2f, 1.8f),
                    GlyphVertex(20.0f, 19.8f, 2.4f),
                    GlyphVertex(4.0f, 19.8f, 2.4f),
                ),
                closed = true,
            ),
            GlyphPolyline(
                listOf(GlyphVertex(10.0f, 12.2f), GlyphVertex(14.0f, 12.2f)),
                role = GlyphRole.Detail,
            ),
        ),
    )
}
