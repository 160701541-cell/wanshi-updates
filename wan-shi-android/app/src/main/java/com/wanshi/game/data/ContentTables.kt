package com.wanshi.game.data

import com.wanshi.game.Grades
import com.wanshi.game.ItemCatalog
import com.wanshi.game.Techniques

/**
 * 内容数据表层入口（架构治理第三批）。
 *
 * 规范：新内容（物品/NPC/地点/功法/丹方…）只加到 data 层数据表，
 * 不在系统代码里硬编码散落。本入口统一登记各数据表的分类与规模，
 * 供界面图鉴、设置页与后续数据文件化迁移读取；存量数据表
 * （ItemCatalog 行表、Techniques 功法表、Regions 区域表）逐步迁入本层，
 * 迁移前经此入口聚合，不改变既有行为。
 */
object ContentTables {

    data class TableInfo(
        val id: String,
        val name: String,
        val entryCount: Int,
        val categories: List<String>
    )

    fun tables(): List<TableInfo> = listOf(
        TableInfo(
            id = "items",
            name = "物品表",
            entryCount = ItemCatalog.all.size,
            categories = ItemCatalog.all.map { it.category }.distinct().sorted()
        ),
        TableInfo(
            id = "techniques",
            name = "功法表",
            entryCount = Techniques.TECHNIQUES.size,
            categories = Techniques.TECHNIQUES.map { it.school }.distinct().sorted()
        ),
        TableInfo(
            id = "grades",
            name = "万物品阶表",
            entryCount = Grades.LADDER.size,
            categories = Grades.LADDER
        )
    )

    fun totalEntries(): Int = tables().sumOf { it.entryCount }
}
