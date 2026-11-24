package com.monicapass.kmp.send.receiver

import kotlinx.coroutines.flow.StateFlow

/** Ephemeral views only; received content and link keys never enter preferences or drafts. */
sealed class BitwardenSendReceiverState {
    object Idle : BitwardenSendReceiverState()
    object Working : BitwardenSendReceiverState()
    class PasswordRequired(val rejected: Boolean = false) : BitwardenSendReceiverState()
    object EmailRequired : BitwardenSendReceiverState()
    class EmailCodeRequired(val resendAvailableAtMillis: Long, val rejected: Boolean = false) : BitwardenSendReceiverState()
    class TextReady(val title: String?, val text: String, val hidden: Boolean,
                    val creatorIdentifier: String?, val expiresAtMillis: Long?) : BitwardenSendReceiverState()
    class FileReady(val title: String?, val fileName: String, val encryptedSize: Long?,
                    val creatorIdentifier: String?, val expiresAtMillis: Long?) : BitwardenSendReceiverState()
    class Failure(val code: BitwardenSendReceiverFailure, val accessMayHaveBeenCounted: Boolean = false,
                  val canRetryFile: Boolean = false) : BitwardenSendReceiverState()
    object Saved : BitwardenSendReceiverState()
    object Closed : BitwardenSendReceiverState()
    final override fun toString(): String = "BitwardenSendReceiverState(redacted)"
}

enum class BitwardenSendReceiverFailure {
    INVALID_LINK, INVALID_TARGET, TARGET_REVIEW_REQUIRED, INVALID_INPUT, BUSY, CLOSED,
    UNSUPPORTED, UNAVAILABLE, REJECTED, RATE_LIMITED, NETWORK, OUTCOME_UNKNOWN,
    INVALID_RESPONSE, WRONG_KEY_OR_DAMAGED, TOO_LARGE, TOKEN_EXPIRED, IO,
}

class SendReceiverReview(val web: String, val api: String, val identity: String, val custom: Boolean)

interface SendReceiverHandle {
    val state: StateFlow<BitwardenSendReceiverState>
    suspend fun open()
    suspend fun password(value: CharArray)
    suspend fun requestEmailCode(value: String)
    suspend fun emailCode(value: CharArray)
    suspend fun saveFile(): Boolean
    fun close()
}

interface SendReceiverFactory {
    val available: Boolean
    /** Parses only, without contacting any server. */
    fun inspect(raw: String): SendReceiverReview
    fun create(raw: String, api: String, identity: String, reviewed: Boolean, requireCurrent: () -> Unit): SendReceiverHandle
}

object UnavailableSendReceiverFactory : SendReceiverFactory {
    override val available = false
    override fun inspect(raw: String): SendReceiverReview = error("Unavailable")
    override fun create(raw: String, api: String, identity: String, reviewed: Boolean, requireCurrent: () -> Unit): SendReceiverHandle = error("Unavailable")
}
