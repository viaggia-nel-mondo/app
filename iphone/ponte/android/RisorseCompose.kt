package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import it.viaggio.giappone.Risorse

@Composable fun painterResource(id: Int): Painter = rememberVectorPainter(Risorse.drawing(id))
@Composable fun stringResource(id: Int): String = Risorse.text(id)
