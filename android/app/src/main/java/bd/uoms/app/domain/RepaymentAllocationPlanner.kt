package bd.uoms.app.domain

/**
 * Explicit institution-approved order for splitting a collection within an installment.
 * No default is provided: callers must choose the policy approved by their institution.
 */
enum class RepaymentComponentOrder {
    INTEREST_THEN_PRINCIPAL,
    PRINCIPAL_THEN_INTEREST
}

data class RepaymentAllocationPolicy(
    val componentOrder: RepaymentComponentOrder
)

data class InstallmentBalanceSnapshot(
    val installmentId: String,
    val installmentNumber: Int,
    val dueAtEpochMs: Long,
    val principalDuePoisha: Long?,
    val interestDuePoisha: Long?,
    val principalPaidPoisha: Long?,
    val interestPaidPoisha: Long?,
    val aggregateDuePoisha: Long,
    val aggregatePaidPoisha: Long
)

data class InstallmentRepaymentAllocation(
    val installmentId: String,
    val installmentNumber: Int,
    val principalPoisha: Long,
    val interestPoisha: Long
) {
    val totalPoisha: Long get() = Math.addExact(principalPoisha, interestPoisha)
}

data class RepaymentAllocationPlan(
    val allocations: List<InstallmentRepaymentAllocation>,
    val allocatedPoisha: Long,
    val unappliedPoisha: Long
)

/**
 * Pure preview planner. It allocates only against installments due on/before the
 * supplied collection timestamp by default. Advance allocation is available only
 * when the caller explicitly enables it; fees and penalties remain excluded.
 */
object RepaymentAllocationPlanner {
    fun plan(
        collectionAmountPoisha: Long,
        collectionAtEpochMs: Long,
        installments: List<InstallmentBalanceSnapshot>,
        policy: RepaymentAllocationPolicy,
        allowAdvancePayment: Boolean
    ): RepaymentAllocationPlan {
        require(collectionAmountPoisha > 0) { "Collection amount must be positive" }
        require(installments.map { it.installmentId }.toSet().size == installments.size) {
            "Duplicate installment IDs"
        }
        require(installments.map { it.installmentNumber }.toSet().size == installments.size) {
            "Duplicate installment numbers"
        }

        var remainingCollection = collectionAmountPoisha
        val allocations = mutableListOf<InstallmentRepaymentAllocation>()
        val dueInstallments = installments
            .filter { allowAdvancePayment || it.dueAtEpochMs <= collectionAtEpochMs }
            .sortedWith(compareBy<InstallmentBalanceSnapshot> { it.dueAtEpochMs }.thenBy { it.installmentNumber })

        for (item in dueInstallments) {
            val principalDue = item.principalDuePoisha
                ?: error("Installment ${item.installmentNumber} has no reconciled principal split")
            val interestDue = item.interestDuePoisha
                ?: error("Installment ${item.installmentNumber} has no reconciled interest split")
            val principalPaid = item.principalPaidPoisha
                ?: error("Installment ${item.installmentNumber} has no reconciled principal payment")
            val interestPaid = item.interestPaidPoisha
                ?: error("Installment ${item.installmentNumber} has no reconciled interest payment")

            require(principalDue >= 0 && interestDue >= 0 && principalPaid >= 0 && interestPaid >= 0)
            require(principalPaid <= principalDue && interestPaid <= interestDue) {
                "Installment component payment exceeds its due amount"
            }
            require(item.aggregateDuePoisha == Math.addExact(principalDue, interestDue)) {
                "Installment aggregate due does not match its components"
            }
            require(item.aggregatePaidPoisha == Math.addExact(principalPaid, interestPaid)) {
                "Installment aggregate paid does not match its components"
            }

            var principalRemaining = principalDue - principalPaid
            var interestRemaining = interestDue - interestPaid
            val before = remainingCollection

            when (policy.componentOrder) {
                RepaymentComponentOrder.INTEREST_THEN_PRINCIPAL -> {
                    val interest = minOf(remainingCollection, interestRemaining)
                    interestRemaining -= interest
                    remainingCollection -= interest
                    val principal = minOf(remainingCollection, principalRemaining)
                    principalRemaining -= principal
                    remainingCollection -= principal
                    if (before != remainingCollection) allocations += InstallmentRepaymentAllocation(
                        item.installmentId, item.installmentNumber, principal, interest
                    )
                }
                RepaymentComponentOrder.PRINCIPAL_THEN_INTEREST -> {
                    val principal = minOf(remainingCollection, principalRemaining)
                    principalRemaining -= principal
                    remainingCollection -= principal
                    val interest = minOf(remainingCollection, interestRemaining)
                    interestRemaining -= interest
                    remainingCollection -= interest
                    if (before != remainingCollection) allocations += InstallmentRepaymentAllocation(
                        item.installmentId, item.installmentNumber, principal, interest
                    )
                }
            }
            if (remainingCollection == 0L) break
        }

        val allocated = collectionAmountPoisha - remainingCollection
        return RepaymentAllocationPlan(allocations, allocated, remainingCollection)
    }
}
