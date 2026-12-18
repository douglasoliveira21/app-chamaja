package br.com.chamaja.app.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry

// Movimento no padrão do Material Design: curto, desacelerando no fim, sem chamar atenção.

private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val DURATION = 300
/** Deslocamento do deslize: uma fração da largura, para não varrer a tela inteira. */
private const val SHIFT = 0.15f

private typealias Scope = AnimatedContentTransitionScope<NavBackStackEntry>

/*
 * Só a tela de cima esmaece; a de baixo apenas desliza. Esmaecer a tela de baixo obrigaria o Android
 * a redesenhá-la inteira numa camada à parte a cada quadro, o que trava telas pesadas como a do mapa.
 */
/** Avançar: a nova tela surge por cima, vindo da direita, enquanto a atual recua um pouco. */
private fun forwardIn() = slideInHorizontally(tween(DURATION, easing = Emphasized)) { (it * SHIFT).toInt() } + fadeIn(tween(DURATION, easing = Emphasized))
private fun forwardOut() = slideOutHorizontally(tween(DURATION, easing = Emphasized)) { -(it * SHIFT / 2).toInt() }
/** Voltar: a tela de cima sai esmaecendo para a direita e revela a anterior. */
private fun backIn() = slideInHorizontally(tween(DURATION, easing = Emphasized)) { -(it * SHIFT / 2).toInt() }
private fun backOut() = slideOutHorizontally(tween(DURATION, easing = Emphasized)) { (it * SHIFT).toInt() } + fadeOut(tween(DURATION, easing = Emphasized))

/** Entre abas da barra inferior não há ida e volta: a tela antiga some e a nova surge com leve zoom. */
private fun tabIn() = fadeIn(tween(210, delayMillis = 90, easing = Emphasized)) + scaleIn(tween(210, delayMillis = 90, easing = Emphasized), initialScale = 0.96f)
private fun tabOut() = fadeOut(tween(90))

/** Telas com mapa só esmaecem: mover o mapa a cada quadro custa caro e trava a animação. */
private fun stillIn() = fadeIn(tween(DURATION, easing = Emphasized))
private fun stillOut() = fadeOut(tween(DURATION, easing = Emphasized))

/** Transições de um NavHost. [tabs] são as rotas da barra inferior; [still], as rotas que não devem deslizar. */
class NavMotion(private val tabs: Set<String> = emptySet(), private val still: Set<String> = emptySet()) {
    private fun Scope.betweenTabs() = initialState.destination.route in tabs && targetState.destination.route in tabs
    private fun Scope.isStill(entry: NavBackStackEntry) = entry.destination.route in still
    val enter: Scope.() -> EnterTransition = { when { betweenTabs() -> tabIn(); isStill(targetState) -> stillIn(); else -> forwardIn() } }
    val exit: Scope.() -> ExitTransition = { when { betweenTabs() -> tabOut(); isStill(initialState) -> stillOut(); else -> forwardOut() } }
    val popEnter: Scope.() -> EnterTransition = { when { betweenTabs() -> tabIn(); isStill(targetState) -> stillIn(); else -> backIn() } }
    val popExit: Scope.() -> ExitTransition = { when { betweenTabs() -> tabOut(); isStill(initialState) -> stillOut(); else -> backOut() } }
}
