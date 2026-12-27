package com.archieapps.calendar.design

import java.util.Locale

private val ptBr: Locale = Locale.forLanguageTag("pt-BR")

fun String.capitalized(): String = replaceFirstChar { it.titlecase(ptBr) }
