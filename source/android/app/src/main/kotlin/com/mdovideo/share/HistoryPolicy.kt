package com.mdovideo.share
internal object HistoryPolicy {
    fun remove(items:List<Transfer>,id:String,active:Set<String>):List<Transfer> =
        items.filterNot{it.id==id && it.state !in active}
}
