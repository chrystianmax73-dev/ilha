package dev.ilha.core

/**
 * Banking apps the island stays away from.
 *
 * The list is a starting point, not a guarantee: new banks appear and package names change.
 * The keyword rule catches most others, and the user can add packages by hand.
 */
object HiddenApps {
    val DEFAULT_BANK_PACKAGES: Set<String> = setOf(
        "com.nu.production", // Nubank
        "com.itau", // Itaú
        "br.com.bb.android", // Banco do Brasil
        "com.bradesco", // Bradesco
        "com.santander.app", // Santander
        "br.com.gabba.Caixa", // Caixa
        "br.com.intermedium", // Inter
        "com.c6bank.app", // C6 Bank
        "com.picpay", // PicPay
        "com.mercadopago.wallet", // Mercado Pago
    )

    private val KEYWORDS = listOf("bank", "banco", "banking")

    fun isBank(packageName: String): Boolean {
        if (packageName in DEFAULT_BANK_PACKAGES) return true
        val lower = packageName.lowercase()
        return KEYWORDS.any { it in lower }
    }

    /** Parses what the user typed: package names split by commas, spaces or new lines. */
    fun parseUserList(raw: String): Set<String> =
        raw.split(',', ' ', '\n', '\t', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
}
