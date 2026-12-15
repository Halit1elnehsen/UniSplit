package com.unisplit.domain.model

@JvmInline
value class MinorAmount(val value: Long) {
    init {
        require(value >= 0L) { "Minor amount must be nonnegative" }
    }
}
