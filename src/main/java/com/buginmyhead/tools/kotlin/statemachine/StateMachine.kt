package com.buginmyhead.tools.kotlin.statemachine

import com.buginmyhead.tools.kotlin.graph.Graph.Companion.nodes
import com.buginmyhead.tools.kotlin.graph.MutableGraph
import com.buginmyhead.tools.kotlin.graph.Tree
import com.buginmyhead.tools.kotlin.graph.Tree.Companion.ancestorsFrom
import com.buginmyhead.tools.kotlin.graph.Tree.Companion.root
import com.buginmyhead.tools.kotlin.graph.Tree.Companion.toTree
import com.buginmyhead.tools.kotlin.statemachine.TypeSafeBroker.Companion.plusAssign

/**
 * A platform-agnostic state machine framework with the following features:
 * - Hierarchical state and event hoisting
 * - Global and local side effect delivery
 * - Unidirectional data flow
 *
 * #### Core concepts
 * ##### Hierarchical state and event hoisting
 * - As a tree data structure has only one root and subtrees recursively on each node,
 *   a root state has substates recursively. See [stateTree].
 * - An event is hoisted.
 *   In other words, it is delivered from any substate to the root state in hierarchical order.
 *   See [pushEvent] passes the hierarchical substate chain to [TransitionFunction.onEvent].
 * ##### Side effect delivery
 * - Each transition can produce side effects.
 * - On each effect is consumed, it is removed from the internal broker. See [pollEffect].
 * ###### Global side effect
 * - Only one is created on each transition.
 * - Independent of any state.
 * - It is designed for one-time events that are not tied to a specific state,
 *   such as showing a toast/snackbar, navigating to another screen, or logging an analytics event.
 * ###### Local side effect
 * - Mapped by each substate via [stateToEffect].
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
 * - **Thread safety**: Confining all [pushEvent] and [pollEffect] calls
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
 * @param nestedStatesAt How to browse first-depth nested states of the [state].
 *  This is repetitively executed to build the [stateTree].
 *  You can consider using such as [fieldPropertyValues] and/or [collectionPropertyValues].
 *  The default implementation uses Kotlin reflection (`memberProperties`).
 *  To avoid the `kotlin-reflect` dependency,
 *  provide an explicit lambda that returns the nested states manually.
 */
class StateMachine<R : TypeSafeBroker.Key<K>, K : Any, G : Any>(
    initialState: R,
    private val transitionFunction: TransitionFunction<R, G>,
    private val nestedStatesAt: (state: TypeSafeBroker.Key<*>) -> Iterable<TypeSafeBroker.Key<*>> =
        { it.fieldPropertyValues() + it.collectionPropertyValues() },
) {

    /**
     * To find the path of states from the sender to the root state when an event is pushed.
     */
    private lateinit var stateTree: Tree<TypeSafeBroker.Key<*>, Unit>

    @Suppress("UNCHECKED_CAST")
    var state: R
        get() = stateTree.root as R
        private set(value) {
            stateTree =
                MutableGraph
                    .from(setOf(value), nestedStatesAt)
                    .toTree()
        }

    init {
        state = initialState
    }

    private var globalEffect: G? = null

    private var stateToEffect = TypeSafeBroker()

    /**
     * Pushes an [event] from the [sender] state to the state machine.
     *
     * Effects produced by this transition are accumulated into the internal broker
     *  via [TypeSafeBroker.plusAssign]. If the same [TypeSafeBroker.Key] produces an effect
     *  in two consecutive [pushEvent] calls before [pollEffect] is called,
     *  the earlier effect is overwritten by the later one.
     *
     * @param sender A state node that must exist in the current [stateTree].
     * @param event The event to push to the [transitionFunction].
     * @throws IllegalArgumentException if [sender] is not in the current [stateTree].
     */
    fun pushEvent(sender: TypeSafeBroker.Key<*>, event: Any) {
        require(sender in stateTree.nodes) {
            "The [sender] state does not exist in the current [stateTree].\n[sender]: $sender"
        }

        val transition =
            transitionFunction.onEvent(stateTree.ancestorsFrom(sender).toList(), state, event)
        state = transition.state
        globalEffect = transition.globalEffect
        stateToEffect += transition.stateToEffect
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
    fun <S : TypeSafeBroker.Key<L>, L : Any> pollEffect(receiver: S): L? =
        stateToEffect.poll(receiver)

    /**
     * Creates a [Context] that bundles the current [state] with [pushEvent] and [pollEffect].
     * Intended for reducing boilerplate when passing state and callbacks down a UI tree.
     *
     * The returned [Context] captures [state] at call time.
     * It is designed to have the same life as [state].
     */
    fun obtainContext() = Context(
        this,
        null,
        state,
    )

    /**
     * A parameter object that bundles a [state] with [pushEvent] and [pollEffect] delegates.
     *
     * Use [with] to navigate to a nested state's context
     *  while reusing the same delegates.
     *
     * @throws IllegalArgumentException if [state] is not in the current [stateTree].
     *
     * @param S The type of the [state].
     * @param L The type of the local side effect mapped by [S].
     */
    data class Context<S : TypeSafeBroker.Key<L>, L : Any>(
        private val stateMachine: StateMachine<*, *, *>,
        private val parent: Context<*, *>?,
        val state: S
    ) {

        init {
            require(state in stateMachine.stateTree.nodes) {
                "[state] does not exist in the current [stateTree].\n[state]: $state"
            }
        }

        fun pushEvent(event: Any) = stateMachine.pushEvent(state, event)

        @Suppress("UNCHECKED_CAST")
        fun pollEffect(): L? = stateMachine.pollEffect(state)

        /**
         * Creates a new [Context] with the given nested [state],
         *  reusing the same [pushEvent] and [pollEffect] delegates.
         *
         * @param T The type of the [state].
         * @param M The type of the local side effect mapped by [T].
         */
        fun <T : TypeSafeBroker.Key<M>, M : Any> with(
            state: T
        ) = Context(
            stateMachine,
            this,
            state
        )

    }

}