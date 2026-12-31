package java.lang

object Long {
    const val MAX_VALUE = kotlin.Long.MAX_VALUE
    fun numberOfTrailingZeros(n: kotlin.Long): Int = n.countTrailingZeroBits()
    fun bitCount(n: kotlin.Long): Int = n.countOneBits()
}
object Integer { fun bitCount(n: Int): Int = n.countOneBits() }