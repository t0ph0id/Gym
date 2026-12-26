package com.gym.app

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSDate
import platform.Foundation.NSNumber
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.HealthKit.HKAuthorizationRequestStatusUnnecessary
import platform.HealthKit.HKHealthStore
import platform.HealthKit.HKMetadataKeyIndoorWorkout
import platform.HealthKit.HKObjectQueryNoLimit
import platform.HealthKit.HKObjectType
import platform.HealthKit.HKQuantityType
import platform.HealthKit.HKQuantityTypeIdentifierActiveEnergyBurned
import platform.HealthKit.HKQuantityTypeIdentifierBasalEnergyBurned
import platform.HealthKit.HKQuantityTypeIdentifierHeartRate
import platform.HealthKit.HKQuery
import platform.HealthKit.HKQueryOptionNone
import platform.HealthKit.HKSampleQuery
import platform.HealthKit.HKStatistics
import platform.HealthKit.HKStatisticsOptionCumulativeSum
import platform.HealthKit.HKStatisticsOptionDiscreteAverage
import platform.HealthKit.HKStatisticsOptionDiscreteMax
import platform.HealthKit.HKStatisticsOptions
import platform.HealthKit.HKStatisticsQuery
import platform.HealthKit.HKUnit
import platform.HealthKit.HKWorkout
import platform.HealthKit.HKWorkoutActivityType
import platform.HealthKit.HKWorkoutActivityTypeCycling
import platform.HealthKit.HKWorkoutActivityTypeElliptical
import platform.HealthKit.HKWorkoutActivityTypeFunctionalStrengthTraining
import platform.HealthKit.HKWorkoutActivityTypeHighIntensityIntervalTraining
import platform.HealthKit.HKWorkoutActivityTypeRowing
import platform.HealthKit.HKWorkoutActivityTypeRunning
import platform.HealthKit.HKWorkoutActivityTypeStairClimbing
import platform.HealthKit.HKWorkoutActivityTypeStairs
import platform.HealthKit.HKWorkoutActivityTypeTraditionalStrengthTraining
import platform.HealthKit.HKWorkoutActivityTypeWalking
import platform.HealthKit.countUnit
import platform.HealthKit.kilocalorieUnit
import platform.HealthKit.minuteUnit
import platform.HealthKit.predicateForSamplesWithStartDate
import platform.HealthKit.unitDividedByUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Apple Health on the iPhone: workouts (e.g. from an Apple Watch) for cardio minutes, and calories
 * and heart rate, like Health Connect on Android. Read only; Gym never writes to Health.
 *
 * iOS never tells an app whether reading was allowed (only whether it has asked), so if reading was
 * turned off, queries simply come back empty.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosHealth {
    private val store by lazy { HKHealthStore() }

    val available: Boolean get() = HKHealthStore.isHealthDataAvailable()

    private fun quantity(id: String?): HKQuantityType? = id?.let { HKQuantityType.quantityTypeForIdentifier(it) }

    private val readTypes: Set<HKObjectType> by lazy {
        setOfNotNull(
            HKObjectType.workoutType(),
            quantity(HKQuantityTypeIdentifierActiveEnergyBurned),
            quantity(HKQuantityTypeIdentifierBasalEnergyBurned),
            quantity(HKQuantityTypeIdentifierHeartRate),
        )
    }

    /** True once the "Allow Gym to read" sheet has been answered (whatever the answer was). */
    private suspend fun asked(): Boolean = suspendCancellableCoroutine { cont ->
        store.getRequestStatusForAuthorizationToShareTypes(emptySet<Any>(), readTypes) { status, _ ->
            if (cont.isActive) cont.resume(status == HKAuthorizationRequestStatusUnnecessary)
        }
    }

    private suspend fun requestAccess(): Unit = suspendCancellableCoroutine { cont ->
        store.requestAuthorizationToShareTypes(null, readTypes) { _, _ -> if (cont.isActive) cont.resume(Unit) }
    }

    /** Whether Gym may query Health, asking first with [ask] if it never has. */
    private suspend fun ready(ask: Boolean): Boolean {
        if (!available) return false
        if (asked()) return true
        if (!ask) return false
        requestAccess()
        return asked()
    }

    suspend fun sessions(from: Long, to: Long, ask: Boolean): List<HealthSession>? {
        if (!ready(ask)) return null
        val workouts: List<HKWorkout> = suspendCancellableCoroutine { cont ->
            val query = HKSampleQuery(
                sampleType = HKObjectType.workoutType(),
                predicate = range(from, to),
                limit = HKObjectQueryNoLimit,
                sortDescriptors = null,
            ) { _, results, _ ->
                if (cont.isActive) cont.resume(results.orEmpty().filterIsInstance<HKWorkout>())
            }
            store.executeQuery(query)
        }
        return workouts.map { w ->
            val start = w.startDate.millis()
            val end = w.endDate.millis()
            val indoor = (w.metadata?.get(HKMetadataKeyIndoorWorkout) as? NSNumber)?.boolValue == true
            HealthSession(
                title = exerciseName(w.workoutActivityType, indoor),
                start = start,
                end = end,
                source = w.sourceRevision.source.name,
                stats = stats(start, end),
                cardio = cardioMove(w.workoutActivityType, indoor),
                walk = w.workoutActivityType == HKWorkoutActivityTypeWalking,
            )
        }.sortedByDescending { it.start }
    }

    suspend fun stats(from: Long, to: Long): HealthStats? {
        if (!ready(ask = false)) return null
        val kcal = HKUnit.kilocalorieUnit()
        // Total calories, as the watch shows for a workout: active plus resting.
        val active = statistic(HKQuantityTypeIdentifierActiveEnergyBurned, HKStatisticsOptionCumulativeSum, from, to)
            ?.sumQuantity()?.doubleValueForUnit(kcal)
        val basal = statistic(HKQuantityTypeIdentifierBasalEnergyBurned, HKStatisticsOptionCumulativeSum, from, to)
            ?.sumQuantity()?.doubleValueForUnit(kcal)
        val bpm = HKUnit.countUnit().unitDividedByUnit(HKUnit.minuteUnit())
        val heart = statistic(HKQuantityTypeIdentifierHeartRate, HKStatisticsOptionDiscreteAverage or HKStatisticsOptionDiscreteMax, from, to)
        return HealthStats(
            kcal = active?.let { it + (basal ?: 0.0) }?.roundToInt()?.takeIf { it > 0 },
            avgBpm = heart?.averageQuantity()?.doubleValueForUnit(bpm)?.roundToInt(),
            maxBpm = heart?.maximumQuantity()?.doubleValueForUnit(bpm)?.roundToInt(),
        ).takeUnless { it.isEmpty }
    }

    /** Health's own statistics merge watch and phone data without counting the same minutes twice. */
    private suspend fun statistic(id: String?, options: HKStatisticsOptions, from: Long, to: Long): HKStatistics? {
        val type = quantity(id) ?: return null
        return suspendCancellableCoroutine { cont ->
            val query = HKStatisticsQuery(quantityType = type, quantitySamplePredicate = range(from, to), options = options) { _, result, _ ->
                if (cont.isActive) cont.resume(result)
            }
            store.executeQuery(query)
        }
    }

    private fun range(from: Long, to: Long) =
        HKQuery.predicateForSamplesWithStartDate(date(from), endDate = date(to), options = HKQueryOptionNone)

    private fun date(millis: Long): NSDate = NSDate.dateWithTimeIntervalSince1970(millis / 1000.0)

    private fun NSDate.millis(): Long = (timeIntervalSince1970 * 1000).toLong()

    /** The [MobilityCatalog] cardio move for a gym-machine workout; null for anything else. */
    private fun cardioMove(type: HKWorkoutActivityType, indoor: Boolean): String? = when (type) {
        HKWorkoutActivityTypeElliptical -> "Elliptical"
        HKWorkoutActivityTypeStairClimbing -> "Stair climber"
        HKWorkoutActivityTypeRowing -> "Rowing machine"
        HKWorkoutActivityTypeCycling -> if (indoor) "Exercise bike" else null
        HKWorkoutActivityTypeRunning -> if (indoor) "Treadmill" else null
        HKWorkoutActivityTypeWalking -> if (indoor) "Treadmill walk" else null
        else -> null
    }

    private fun exerciseName(type: HKWorkoutActivityType, indoor: Boolean): String = when (type) {
        HKWorkoutActivityTypeElliptical -> "Elliptical"
        HKWorkoutActivityTypeStairClimbing -> "Stair climber"
        HKWorkoutActivityTypeStairs -> "Stairs"
        HKWorkoutActivityTypeRowing -> "Rowing machine"
        HKWorkoutActivityTypeCycling -> if (indoor) "Exercise bike" else "Cycling"
        HKWorkoutActivityTypeRunning -> if (indoor) "Treadmill" else "Run"
        HKWorkoutActivityTypeWalking -> if (indoor) "Treadmill walk" else "Walk"
        HKWorkoutActivityTypeHighIntensityIntervalTraining -> "HIIT"
        HKWorkoutActivityTypeTraditionalStrengthTraining -> "Strength training"
        HKWorkoutActivityTypeFunctionalStrengthTraining -> "Functional strength"
        else -> "Workout"
    }
}
