package vn.rentora.core.designsystem

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser

enum class RentoraSymbol(
    pathData: String,
    autoMirror: Boolean = false,
    filled: Boolean = false,
) {
    Home("M3,10.5 L12,3 L21,10.5 M5,9 V20 H10 V14 H14 V20 H19 V9"),
    Search("M16,10 A6,6 0 1,1 4,10 A6,6 0 0,1 16,10 Z M14.5,14.5 L20,20"),
    Heart("M12,20 S3,14 3,8.8 C3,4 9,3 12,7 C15,3 21,4 21,8.8 C21,14 12,20 12,20 Z"),
    HeartFilled("M12,20 S3,14 3,8.8 C3,4 9,3 12,7 C15,3 21,4 21,8.8 C21,14 12,20 12,20 Z", filled = true),
    Compass("M21,12 A9,9 0 1,1 3,12 A9,9 0 0,1 21,12 Z M16,8 L14,14 L8,16 L10,10 Z"),
    Flag("M5,21 V4 H12 L13.5,6 H19 V15 H12 L10.5,13 H5"),
    Chat("M4,5 H20 V16 H10 L4,20 Z M8,9 H16 M8,12 H13"),
    Profile("M16,7 A4,4 0 1,1 8,7 A4,4 0 0,1 16,7 Z M4,21 V19 A8,8 0 0,1 20,19 V21"),
    Building("M4,21 H21 M6,21 V4 H16 V21 M16,10 H20 V21 M9,8 H10 M12,8 H13 M9,12 H10 M12,12 H13 M9,16 H10 M12,16 H13"),
    More("M5,12 H5.1 M12,12 H12.1 M19,12 H19.1"),
    Back("M19,12 H5 M11,6 L5,12 L11,18", autoMirror = true),
    ArrowForward("M5,12 H19 M13,6 L19,12 L13,18", autoMirror = true),
    ChevronRight("M9,6 L15,12 L9,18", autoMirror = true),
    ChevronDown("M6,9 L12,15 L18,9"),
    Close("M6,6 L18,18 M18,6 L6,18"),
    Filter("M4,6 H20 M4,12 H20 M4,18 H20 M8,4 V8 M16,10 V14 M10,16 V20"),
    Location("M19,10 C19,15 12,21 12,21 S5,15 5,10 A7,7 0 1,1 19,10 Z M14.5,10 A2.5,2.5 0 1,1 9.5,10 A2.5,2.5 0 0,1 14.5,10 Z"),
    Calendar("M4,6 H20 V21 H4 Z M4,10 H20 M8,3 V7 M16,3 V7 M8,14 H10 M14,14 H16 M8,17 H10"),
    Settings("M12,3 L14,5.5 L17,5 L19,8 L18,11 L21,13 L20,16 L17,17 L16,20 L12,21 L10,18.5 L7,19 L5,16 L6,13 L3,11 L4,8 L7,7 L8,4 Z M15,12 A3,3 0 1,1 9,12 A3,3 0 0,1 15,12 Z"),
    Notification("M5,17 H19 L17,14 V9 A5,5 0 0,0 7,9 V14 Z M10,20 A2.2,2.2 0 0,0 14,20"),
    Plus("M12,5 V19 M5,12 H19"),
    Minus("M5,12 H19"),
    Check("M5,12 L10,17 L19,7"),
    Success("M21,12 A9,9 0 1,1 3,12 A9,9 0 0,1 21,12 Z M7.5,12 L10.5,15 L16.5,9"),
    Warning("M12,4 L22,20 H2 Z M12,9 V13 M12,16 H12.1"),
    Error("M21,12 A9,9 0 1,1 3,12 A9,9 0 0,1 21,12 Z M12,7 V12 M12,16 H12.1"),
    Info("M21,12 A9,9 0 1,1 3,12 A9,9 0 0,1 21,12 Z M12,11 V17 M12,7 H12.1"),
    Visibility("M2,12 C7,4 17,4 22,12 C17,20 7,20 2,12 Z M15,12 A3,3 0 1,1 9,12 A3,3 0 0,1 15,12 Z"),
    VisibilityOff("M3,3 L21,21 M9,6.5 C14,4.8 19,7 22,12 C21,13.7 19.7,15 18,16.1 M15,17.5 C10,19.2 5,17 2,12 C3,10.3 4.3,9 6,7.9"),
    Mail("M3,5 H21 V19 H3 Z M3,6 L12,13 L21,6"),
    Lock("M5,10 H19 V21 H5 Z M8,10 V7 A4,4 0 0,1 16,7 V10 M12,14 V17"),
    Phone("M8,3 H5 C2,6 5,13 8,16 C11,19 18,22 21,19 V16 L16,14 L14,16 C11,15 9,13 8,10 L10,8 Z"),
    Share("M8,12 L16,7 M8,12 L16,17 M8,12 A2.5,2.5 0 1,1 3,12 A2.5,2.5 0 0,1 8,12 Z M21,6 A2.5,2.5 0 1,1 16,6 A2.5,2.5 0 0,1 21,6 Z M21,18 A2.5,2.5 0 1,1 16,18 A2.5,2.5 0 0,1 21,18 Z"),
    Camera("M3,7 H7 L9,4 H15 L17,7 H21 V20 H3 Z M16,13 A4,4 0 1,1 8,13 A4,4 0 0,1 16,13 Z"),
    Image("M3,4 H21 V20 H3 Z M3,17 L8,12 L12,16 L16,11 L21,16 M16,8 H16.1"),
    Document("M6,3 H14 L19,8 V21 H6 Z M14,3 V8 H19 M9,12 H16 M9,16 H16"),
    Wallet("M3,6 H20 V20 H3 Z M3,6 L17,3 V6 M21,11 H15 A3,3 0 0,0 15,17 H21 Z M15,14 H15.1"),
    Grid("M4,4 H10 V10 H4 Z M14,4 H20 V10 H14 Z M4,14 H10 V20 H4 Z M14,14 H20 V20 H14 Z"),
    List("M8,6 H20 M8,12 H20 M8,18 H20 M4,6 H4.1 M4,12 H4.1 M4,18 H4.1"),
    Clock("M21,12 A9,9 0 1,1 3,12 A9,9 0 0,1 21,12 Z M12,7 V12 L15,14"),
    Send("M3,4 L21,12 L3,20 L6,12 Z M6,12 H21", autoMirror = true),
    Edit("M4,16 L16,4 L20,8 L8,20 H4 Z M13,7 L17,11"),
    Key("M15,8 A4,4 0 1,1 7,8 A4,4 0 0,1 15,8 Z M14,11 L21,18 M18,15 L16,17 M20,17 L18,19"),
    Tool("M14,5 A5,5 0 0,0 8,11 L3,17 A2.5,2.5 0 0,0 7,21 L13,15 A5,5 0 0,0 19,9 L16,12 L13,9 L16,6 Z"),
    Logout("M12,4 H4 V20 H12 M9,12 H21 M17,8 L21,12 L17,16", autoMirror = true),
    WifiOff("M3,3 L21,21 M7,12 A9,9 0 0,1 10,10.6 M14,10.5 A9,9 0 0,1 17,12 M3,8 A14,14 0 0,1 5.5,6.4 M9,5.2 A14,14 0 0,1 21,8 M10,15 A3,3 0 0,1 14,15 M12,19 H12.1"),
    Inbox("M3,15 L6,5 H18 L21,15 V20 H3 Z M3,15 H8 L10,17 H14 L16,15 H21"),
    Star("M12,3 L15,9 L22,10 L17,15 L18,22 L12,19 L6,22 L7,15 L2,10 L9,9 Z"),
    ;

    internal val vector by lazy {
        ImageVector.Builder(
            name = name,
            defaultWidth = RentoraSizes.icon,
            defaultHeight = RentoraSizes.icon,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = autoMirror,
        ).addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            fill = if (filled) SolidColor(Color.Black) else null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
    }
}

@Composable
fun RentoraIcon(
    symbol: RentoraSymbol,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Icon(
        imageVector = symbol.vector,
        contentDescription = contentDescription,
        modifier = modifier.size(RentoraSizes.icon),
        tint = tint,
    )
}
