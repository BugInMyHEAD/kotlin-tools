package com.buginmyhead.tools.kotlin.statemachine

import com.buginmyhead.tools.kotlin.statemachine.StateMachine.Context

/**
 * A function that defines how the state machine transitions from one state to another
 *  in response to an event.
 *
 * @param R The type of the root state.
 * @param G The type of the global side effect.
 */
fun interface TransitionFunction<R : TypeSafeBroker.Key<*>, G : Any> {

    /**
     * Implementation is highly recommended to be pure.
     *
     * @param contexts The list of contexts from the [event] sender context to the root context. It guarantees that
     *  the first element is the [event] sender context and the last element is the [root] context.
     */
    fun onEvent(contexts: List<Context<*, *>>, root: R, event: Any): Transition<R, G>

    /**
     * The default implementation of [TransitionFunction]
     *  that creates a [Scope] and passes it to [Scope.onEvent].
     *
     * @param R The type of the root state.
     * @param G The type of the global side effect.
     */
    fun interface WithScope<R : TypeSafeBroker.Key<*>, G : Any> : TransitionFunction<R, G> {

        /**
         * @see TransitionFunction.onEvent
         */
        fun Scope<R, G>.onEvent(
            contexts: List<Context<*, *>>,
            root: R,
            event: Any
        ): Transition<R, G>

        override fun onEvent(
            contexts: List<Context<*, *>>,
            root: R,
            event: Any
        ): Transition<R, G> {
            val scope = object : Scope<R, G> {
                override val stateToEffect = TypeSafeBroker()
            }
            return scope.onEvent(contexts, root, event)
        }

        /**
         * @param R The type of the root state.
         * @param G The type of the global side effect.
         */
        interface Scope<R : TypeSafeBroker.Key<*>, G : Any> {

            val stateToEffect: TypeSafeBroker

            fun transit(
                root: R,
                globalEffect: G
            ) = Transition(
                root,
                globalEffect,
                stateToEffect
            )

        }

    }

}