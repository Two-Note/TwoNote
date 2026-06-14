package org.twonote.plugins.sync.crdt

internal sealed class ListEdit<out T> {
    data class Equal<T>(val item: T) : ListEdit<T>()
    data class Insert<T>(val item: T) : ListEdit<T>()
    data class Delete<T>(val item: T) : ListEdit<T>()
}

internal fun <T> myersDiffList(a: List<T>, b: List<T>): List<ListEdit<T>> {
    val n = a.size
    val m = b.size
    val dp = Array(n + 1) { IntArray(m + 1) }

    for (i in 1..n) {
        for (j in 1..m) {
            if (a[i - 1] == b[j - 1]) {
                dp[i][j] = dp[i - 1][j - 1] + 1
            } else {
                dp[i][j] = maxOf(dp[i - 1][j], dp[i][j - 1])
            }
        }
    }

    val ops = mutableListOf<ListEdit<T>>()
    var i = n
    var j = m

    while (i > 0 && j > 0) {
        if (a[i - 1] == b[j - 1]) {
            ops.add(ListEdit.Equal(a[i - 1]))
            i--
            j--
        } else if (dp[i - 1][j] >= dp[i][j - 1]) {
            ops.add(ListEdit.Delete(a[i - 1]))
            i--
        } else {
            ops.add(ListEdit.Insert(b[j - 1]))
            j--
        }
    }

    while (i > 0) {
        ops.add(ListEdit.Delete(a[i - 1]))
        i--
    }

    while (j > 0) {
        ops.add(ListEdit.Insert(b[j - 1]))
        j--
    }

    ops.reverse()
    return ops
}
