package net.seilent.funekit.screens.eq

import net.seilent.funekit.screens.host.TypedAsk

fun EqEntry.ask(): TypedAsk = TypedAsk(title, start, text, extras, unit, decimals, min, max, refusal, done, reopen, adjust)
