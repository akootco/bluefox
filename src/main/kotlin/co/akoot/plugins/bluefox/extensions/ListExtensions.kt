package co.akoot.plugins.bluefox.extensions

import kotlin.random.Random

fun <T> List<T>.shift(amount: Int = Random.nextInt(size)): List<T> {
    val shift = amount.mod(size)
    return drop(shift) + take(shift)
}