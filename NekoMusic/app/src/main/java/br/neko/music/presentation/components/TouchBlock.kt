package br.neko.music.presentation.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Telas sobrepostas (player/configurações) ficam num Box acima da biblioteca. No Compose, um irmão SEM tratador de
 * toque deixa o evento "atravessar" para a camada de baixo; basta existir um pointerInput na tela de cima para que o
 * toque pare nela.
 *
 * NÃO consumir os eventos aqui: listas, botões e pager conferem de novo, no fim da entrega, se alguém consumiu o
 * movimento e, nesse caso, cancelam o gesto. Era isso que travava a rolagem em arrastes lentos (ex.: Moto G8).
 */
fun Modifier.blockTouchesBehind(): Modifier = pointerInput(Unit) { }
