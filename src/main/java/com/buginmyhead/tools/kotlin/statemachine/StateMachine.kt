package com.buginmyhead.tools.kotlin.statemachine

import com.buginmyhead.tools.kotlin.graph.Graph.Companion.nodes
import com.buginmyhead.tools.kotlin.graph.MutableGraph
import com.buginmyhead.tools.kotlin.graph.Tree
import com.buginmyhead.tools.kotlin.graph.Tree.Companion.ancestorsFrom
import com.buginmyhead.tools.kotlin.graph.Tree.Companion.root
import com.buginmyhead.tools.kotlin.graph.Tree.Companion.toTree
import com.buginmyhead.tools.kotlin.statemachine.TypeSafeBroker.Companion.plusAssign
import kotlin.reflect.KProperty0
import kotlin.reflect.KProperty1
import kotlin.reflect.full.memberProperties

/**
 * A platform-agnostic state machine framework with the following features:
 * - Hierarchical state and event hoisting
 * - Global and local side effect delivery
 * - Unidirectional data flow
 *
 * #### Core concepts
 * ##### Hierarchical state and event hoisting
 * - As a tree data structure has only one root and subtrees recursively on each node,
 *   a root state has substates recursively. See [contextTree].
 * - An event is hoisted.
 *   In other words, it is delivered from any substate to the root state in hierarchical order.
 *   See [pushEvent] passes the hierarchical substate chain to [TransitionFunction.onEvent].
 * ##### Side effect delivery
 * - Each transition can produce side effects.
 * - On each effect is consumed, it is removed from the internal broker. See [pollLocalEffect].
 * ###### Global side effect
 * - Only one is created on each transition.
 * - Independent of any state.
 * - It is designed for one-time events that are not tied to a specific state,
 *   such as showing a toast/snackbar, navigating to another screen, or logging an analytics event.
 * ###### Local side effect
 * - Mapped by each substate via [localEffects].
 * - It is designed for state-specific side effects,
 *   such as showing a tooltip for a specific button, or triggering a local animation.
 *
 * #### Out-of-scope features of this framework
 * - Asynchronous event handling: The [transitionFunction] is designed to be synchronous.
 *   For asynchronous operations, consider using a separate coroutine scope or thread,
 *   and pushing events upon completion.
 * - Effect queueing: The current design allows only one effect per state before it is polled.
 *   For multiple effects, consider using a queue or list as the effect type.
 * - **State observation**: Wrapping [state] with a reactive primitive
 *   (e.g., `StateFlow`, `LiveData`, Compose `State`) after each [pushEvent].
 * - **Thread safety**: Confining all [pushEvent] and [pollLocalEffect] calls
 *   to a single thread (e.g., main thread), or using a `Mutex`.
 * - **State persistence**: Saving [state] to a persistence mechanism
 *   (e.g., `SavedStateHandle`) and restoring it via [initialState].
 *
 * @param R The type of the root state.
 * @param K The type of the local side effect mapped by [R].
 * @param G The type of the global side effect.
 * @param initialState The initial state of the state machine.
 *  Can be a restored state from a persistence mechanism.
 * @param transitionFunction A pure function to determine the next state and effects
 *  when an event is pushed.
 */
class StateMachine<R : TypeSafeBroker.Key<K>, K : Any, G : Any>(
    initialState: R,
    private val transitionFunction: TransitionFunction<R, G>
) {

    /**
     * To find the path of states from the sender to the root state when an event is pushed.
     */
    private lateinit var contextTree: Tree<Context<*, *>, Unit>

    @Suppress("UNCHECKED_CAST")
    var state: R
        get() = contextTree.root.state as R
        private set(value) {
            contextTree =
                MutableGraph
                    .from<Context<*, *>>(setOf(Context(this, Context.RootPath, value))) { context ->
                        context.browseFields() + context.browseIterables() + context.browseMaps()
                    }
                    .toTree()
        }

    init {
        state = initialState
    }

    private var globalEffect: G? = null

    private var localEffects = TypeSafeBroker()

    /**
     * Pushes an [event] from the [sender] context to the state machine.
     *
     * Effects produced by this transition are accumulated into the internal broker
     *  via [TypeSafeBroker.plusAssign]. If the same [TypeSafeBroker.Key] produces an effect
     *  in two consecutive [pushEvent] calls before [pollLocalEffect] is called,
     *  the earlier effect is overwritten by the later one.
     *
     * @throws IllegalArgumentException if a context's state is not in the current [contextTree].
     *
     * @param sender A context that must exist in the current [contextTree].
     * @param event The event to push to the [transitionFunction].
     */
    fun pushEvent(sender: Context<*, *>, event: Any) {
        require(sender in contextTree.nodes) {
            "The [sender] context does not exist in the current [contextTree].\n[sender]: $sender"
        }

        val transition =
            transitionFunction.onEvent(contextTree.ancestorsFrom(sender).toList(), state, event)
        state = transition.state
        globalEffect = transition.globalEffect
        localEffects += transition.stateToEffect
    }

    /**
     * Removes and returns the global side effect or `null`.
     */
    fun pollGlobalEffect(): G? =
        globalEffect.also { globalEffect = null }

    /**
     * Removes and returns the local side effect associated with the [receiver] state,
     *  or `null` if no effect exists for it.
     */
    fun <S : TypeSafeBroker.Key<L>, L : Any> pollLocalEffect(receiver: S): L? =
        localEffects.poll(receiver)

    /**
     * Creates a [Context] that bundles the current [state] with [pushEvent] and [pollLocalEffect].
     * Intended for reducing boilerplate when passing state and callbacks down a UI tree.
     *
     * The returned [Context] captures [state] at call time.
     * It is designed to have the same life as [state].
     */
    @Suppress("UNCHECKED_CAST")
    fun obtainContext() = contextTree.root as Context<R, K>

    /**
     * A parameter object that bundles a [state] with [pushEvent] and [pollEffect] delegates.
     *
     * Use [digIntoField], [digIntoIterable], [digIntoMap] to navigate to a nested state's context
     *  while reusing the same delegates.
     *
     * @throws IllegalArgumentException if [state] is not in the current [contextTree].
     *
     * @param S The type of the [state].
     * @param L The type of the local side effect mapped by [S].
     */
    class Context<S : TypeSafeBroker.Key<L>, L : Any>(
        val stateMachine: StateMachine<*, *, *>,
        val path: Path,
        val state: S
    ) {

        fun pushEvent(event: Any) = stateMachine.pushEvent(this, event)

        fun pollEffect(): L? = stateMachine.pollLocalEffect(state)

        /**
         * Creates a new [Context] with a nested state from a property of the current [state].
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        inline fun <T : TypeSafeBroker.Key<M>, M : Any> digIntoField(
            getProperty: (state: S) -> KProperty0<T?>
        ): Context<T, M>? =
            digIntoField(getProperty(state))

        /**
         * Creates a new [Context] with a nested state from a property of the current [state].
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        @Suppress("UNCHECKED_CAST")
        fun <T : TypeSafeBroker.Key<M>, M : Any> digIntoField(
            property: KProperty0<T?>
        ): Context<T, M>? =
            digIntoField(
                state::class.memberProperties
                    .find { it.name == property.name } as KProperty1<S, T?>
            )

        /**
         * Creates a new [Context] with a nested state from a property of the current [state].
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        @Suppress("UNCHECKED_CAST")
        fun <T : TypeSafeBroker.Key<M>, M : Any> digIntoField(
            property: KProperty1<S, T?>
        ): Context<T, M>? =
            stateMachine.contextTree.outs.getValue(this)
                .find { it.path is FieldPath && it.path.property == property } as? Context<T, M>

        /**
         * Creates a new [Context] with a nested state from a [Iterable] property
         *  of the current [state].
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        inline fun <T : TypeSafeBroker.Key<M>, M : Any> digIntoIterable(
            getProperty: (state: S) -> KProperty0<Iterable<T?>?>
        ): List<Context<T, M>> =
            digIntoIterable(getProperty(state))

        /**
         * Creates a new [Context] with a nested state from a [Iterable] property
         *  of the current [state].
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        @Suppress("UNCHECKED_CAST")
        fun <T : TypeSafeBroker.Key<M>, M : Any> digIntoIterable(
            property: KProperty0<Iterable<T?>?>
        ): List<Context<T, M>> =
            digIntoIterable(
                state::class.memberProperties
                    .find { it.name == property.name } as KProperty1<S, Iterable<T?>?>
            )

        /**
         * Creates a new [Context] with a nested state from a [Iterable] property
         *  of the current [state].
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        @Suppress("UNCHECKED_CAST")
        fun <T : TypeSafeBroker.Key<M>, M : Any> digIntoIterable(
            property: KProperty1<S, Iterable<T?>?>
        ): List<Context<T, M>> =
            stateMachine.contextTree.outs.getValue(this)
                .filter { it.path is IndexPath && it.path.property == property }
                .sortedBy { (it.path as IndexPath).index as Int } as List<Context<T, M>>

        /**
         * Creates a new [Context] with a nested state from a [Map] property of the current [state].
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        inline fun <K, T : TypeSafeBroker.Key<M>, M : Any> digIntoMap(
            getProperty: (state: S) -> KProperty0<Map<K, T?>?>
        ): Map<K, Context<T, M>> =
            digIntoMap(getProperty(state))

        /**
         * Creates a new [Context] with a nested state from a [Map] property of the current [state].
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        @Suppress("UNCHECKED_CAST")
        fun <K, T : TypeSafeBroker.Key<M>, M : Any> digIntoMap(
            property: KProperty0<Map<K, T?>?>
        ): Map<K, Context<T, M>> =
            digIntoMap(
                state::class.memberProperties
                    .find { it.name == property.name } as KProperty1<S, Map<K, T?>?>
            )

        /**
         * Creates a new [Context] with a nested state from a [Map] property of the current [state].
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        @Suppress("UNCHECKED_CAST")
        fun <K, T : TypeSafeBroker.Key<M>, M : Any> digIntoMap(
            property: KProperty1<S, Map<K, T?>?>
        ): Map<K, Context<T, M>> =
            stateMachine.contextTree.outs.getValue(this)
                .filter { it.path is IndexPath && it.path.property == property }
                .associateBy { (it.path as IndexPath).index } as Map<K, Context<T, M>>

        sealed interface Path

        data object RootPath : Path

        data class FieldPath(
            val property: KProperty1<*, *>
        ) : Path

        data class IndexPath(
            val property: KProperty1<*, *>,
            val index: Any?
        ) : Path

    }

}