package pt.ubi.di.pdm.ecotrack.ui.conquistas

import android.content.Context
import androidx.annotation.StringRes
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.domain.Medal

@StringRes
private fun Medal.nameRes() = when (this) {
    Medal.PRIMEIRO_PASSO -> R.string.medalha_primeiro_passo
    Medal.SETE_DIAS -> R.string.medalha_sete_dias
    Medal.AGUA_AMIGA -> R.string.medalha_agua_amiga
    Medal.VEGETARIANO -> R.string.medalha_vegetariano
    Medal.PE_LEVE -> R.string.medalha_pe_leve
    Medal.TRINTA_DIAS -> R.string.medalha_trinta_dias
    Medal.RECICLADOR -> R.string.medalha_reciclador
    Medal.BIKE_HERO -> R.string.medalha_bike_hero
    Medal.ECO_HEROI -> R.string.medalha_eco_heroi
}

@StringRes
private fun Medal.howRes() = when (this) {
    Medal.PRIMEIRO_PASSO -> R.string.medalha_como_primeiro_passo
    Medal.SETE_DIAS -> R.string.medalha_como_sete_dias
    Medal.AGUA_AMIGA -> R.string.medalha_como_agua_amiga
    Medal.VEGETARIANO -> R.string.medalha_como_vegetariano
    Medal.PE_LEVE -> R.string.medalha_como_pe_leve
    Medal.TRINTA_DIAS -> R.string.medalha_como_trinta_dias
    Medal.RECICLADOR -> R.string.medalha_como_reciclador
    Medal.BIKE_HERO -> R.string.medalha_como_bike_hero
    Medal.ECO_HEROI -> R.string.medalha_como_eco_heroi
}

fun medalName(context: Context, medal: Medal): String = context.getString(medal.nameRes())

fun medalHow(context: Context, medal: Medal): String = context.getString(medal.howRes())

fun medalDescription(context: Context, medal: Medal, unlocked: Boolean): String =
    context.getString(
        if (unlocked) R.string.conquistas_medalha_desbloqueada else R.string.conquistas_medalha_bloqueada,
        medalName(context, medal),
    )
