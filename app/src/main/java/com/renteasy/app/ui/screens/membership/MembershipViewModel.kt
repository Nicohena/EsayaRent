package com.renteasy.app.ui.screens.membership

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.renteasy.app.data.repository.WorkerMembershipRepository
import com.renteasy.app.domain.model.MEMBERSHIP_FEE_ETB
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import javax.inject.Inject

enum class MembershipPhase {
    IDLE,
    STARTING,
    AWAITING_PAYMENT,
    SUCCESS,
    ERROR
}

data class MembershipUiState(
    val phase: MembershipPhase = MembershipPhase.IDLE,
    val txRef: String? = null,
    val amountEtb: Int = MEMBERSHIP_FEE_ETB,
    val message: String? = null
) {
    val isBusy: Boolean
        get() = phase == MembershipPhase.STARTING || phase == MembershipPhase.AWAITING_PAYMENT
}

/** Starts the Chapa checkout for the yearly renter membership and polls until it is paid. */
@HiltViewModel
class MembershipViewModel @Inject constructor(
    private val repository: WorkerMembershipRepository
) : ViewModel() {

    private val _state = MutableStateFlow(MembershipUiState())
    val state: StateFlow<MembershipUiState> = _state.asStateFlow()

    private var paymentJob: Job? = null

    fun pay(openCheckout: (String) -> Unit) {
        if (_state.value.isBusy) return

        paymentJob?.cancel()
        paymentJob = viewModelScope.launch {
            _state.value = MembershipUiState(phase = MembershipPhase.STARTING)

            val result = repository.createIntent()
            val intent = result.getOrNull()
            if (intent == null) {
                fail(result.exceptionOrNull()?.message ?: "Could not start the membership payment.")
                return@launch
            }

            val checkoutUrl = intent.checkoutUrl?.trim().orEmpty()
            val txRef = intent.txRef?.trim().orEmpty()
            if (checkoutUrl.isBlank() || txRef.isBlank()) {
                fail("The payment server returned an incomplete checkout.")
                return@launch
            }

            openCheckout(checkoutUrl)
            awaitPaid(txRef, intent.amount ?: MEMBERSHIP_FEE_ETB)
        }
    }

    fun retry(openCheckout: (String) -> Unit) {
        val current = _state.value
        if (current.isBusy) return

        val txRef = current.txRef?.trim().orEmpty()
        if (txRef.isNotBlank()) {
            paymentJob?.cancel()
            paymentJob = viewModelScope.launch {
                awaitPaid(txRef, current.amountEtb)
            }
            return
        }
        pay(openCheckout)
    }

    fun reportCheckoutFailure(message: String) {
        paymentJob?.cancel()
        fail(message)
    }

    fun consumeMessage() {
        _state.value = _state.value.copy(message = null)
    }

    private suspend fun awaitPaid(txRef: String, amountEtb: Int) {
        _state.value = _state.value.copy(
            phase = MembershipPhase.AWAITING_PAYMENT,
            txRef = txRef,
            amountEtb = amountEtb,
            message = null
        )

        try {
            withTimeout(VERIFY_TIMEOUT_MS) {
                while (isActive) {
                    val payment = repository.verifyPayment(txRef).getOrNull()
                    val status = payment?.status?.trim()?.uppercase().orEmpty()
                    val rawStatus = payment?.rawStatus?.trim()?.uppercase().orEmpty()

                    when {
                        status == "PAID" -> {
                            _state.value = _state.value.copy(
                                phase = MembershipPhase.SUCCESS,
                                message = "Membership is active for one year."
                            )
                            return@withTimeout
                        }
                        status in FAILED_STATUSES || rawStatus in FAILED_STATUSES -> {
                            _state.value = _state.value.copy(txRef = null)
                            fail("Payment was not completed. You can try again.")
                            return@withTimeout
                        }
                    }

                    delay(POLL_INTERVAL_MS)
                }
            }
        } catch (e: TimeoutCancellationException) {
            fail("Payment is still being confirmed. Tap Check again in a moment.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e.message ?: "Could not confirm this payment. Please try again.")
        }
    }

    private fun fail(message: String) {
        _state.value = _state.value.copy(
            phase = MembershipPhase.ERROR,
            message = message
        )
    }

    override fun onCleared() {
        paymentJob?.cancel()
        super.onCleared()
    }

    private companion object {
        const val POLL_INTERVAL_MS = 3_000L
        const val VERIFY_TIMEOUT_MS = 180_000L
        val FAILED_STATUSES = setOf("FAILED", "CANCELLED", "REFUNDED", "DECLINED")
    }
}
