package com.buginmyhead.tools.kotlin.statemachine

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FreeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

internal class StateMachineTest : FreeSpec({
    "pushEvent updates state" {
        val b = State()
        val a = State()
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            transit(b, Unit)
        }
        val machine = StateMachine(a, transitionFunction)

        machine.state shouldBe a
        machine.pushEvent(listOf(machine.obtainContext()), "event")
        machine.state shouldBe b
    }

    "default implementation browses all nested field states" {
        var contextsCaptured: List<StateMachine.Context<*, *>>? = null

        val c = State()
        val b = State(child = c)
        val a = State(child = b)
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            contextsCaptured = contexts
            transit(root, Unit)
        }
        val machine = StateMachine(a, transitionFunction)
        val ctxA = machine.obtainContext()
        val ctxB = ctxA.digIntoField { it::child }!!
        val ctxC = ctxB.digIntoField { it::child }!!

        machine.pushEvent(listOf(ctxC, ctxB, ctxA), Any())

        contextsCaptured shouldBe listOf(ctxC, ctxB, ctxA)
    }

    "default implementation browses all nested states in collection" {
        var contextsCaptured: List<StateMachine.Context<*, *>>? = null

        val c = State()
        val b = State(children = setOf(c))
        val a = State(children = listOf(b))
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            contextsCaptured = contexts
            transit(root, Unit)
        }
        val machine = StateMachine(a, transitionFunction)
        val ctxA = machine.obtainContext()
        val ctxB = ctxA.digIntoIterable { it::children }.first()
        val ctxC = ctxB.digIntoIterable { it::children }.first()

        machine.pushEvent(listOf(ctxC, ctxB, ctxA), Any())

        contextsCaptured shouldBe listOf(ctxC, ctxB, ctxA)
    }

    "TransitionFunction onEvent receives the provided contexts" {
        var contextsCaptured: List<StateMachine.Context<*, *>>? = null

        val c = State()
        val b = State(children = listOf(c))
        val a = State(child = b)
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            contextsCaptured = contexts
            transit(root, Unit)
        }
        val machine = StateMachine(a, transitionFunction)
        val ctxA = machine.obtainContext()
        val ctxB = ctxA.digIntoField { it::child }!!
        val ctxC = ctxB.digIntoIterable { it::children }.first()

        machine.pushEvent(listOf(ctxC, ctxB, ctxA), "event")
        contextsCaptured shouldBe listOf(ctxC, ctxB, ctxA)

        machine.pushEvent(listOf(ctxB, ctxA), "event")
        contextsCaptured shouldBe listOf(ctxB, ctxA)

        machine.pushEvent(listOf(ctxA), "event")
        contextsCaptured shouldBe listOf(ctxA)
    }

    "TransitionFunction onEvent stores effect retrievable by pollLocalEffect and is removed after polling" {
        val b = State()
        val a = State(child = b)
        val transitionFunction = TransitionFunction.WithScope<State, Int, Int> { contexts, root, event ->
            contexts.forEach { context ->
                localEffects[context.state as State] = event as Int
            }
            transit(root, event as Int)
        }
        val machine = StateMachine(a, transitionFunction)
        val ctxA = machine.obtainContext()
        val ctxB = ctxA.digIntoField { it::child }!!

        machine.pushEvent(listOf(ctxB, ctxA), 13)
        machine.pollGlobalEffect() shouldBe 13
        machine.pollGlobalEffect() shouldBe null
        machine.pollLocalEffect(b) shouldBe 13
        machine.pollLocalEffect(b) shouldBe null
        machine.pollLocalEffect(a) shouldBe 13
        machine.pollLocalEffect(a) shouldBe null

        machine.pushEvent(listOf(ctxA), 17)
        machine.pollGlobalEffect() shouldBe 17
        machine.pollGlobalEffect() shouldBe null
        machine.pollLocalEffect(b) shouldBe null
        machine.pollLocalEffect(b) shouldBe null
        machine.pollLocalEffect(a) shouldBe 17
        machine.pollLocalEffect(a) shouldBe null
    }

    "obtainContext creates context with current state and delegates" {
        val b = State()
        val a = State(child = b)
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
             localEffects[contexts.first().state as State] = event as Int
             transit(root, Unit)
        }
        val machine = StateMachine(a, transitionFunction)
        val context = machine.obtainContext()

        context shouldBe machine.obtainContext()
        context.pushEvent(13)
        context.pollEffect() shouldBe 13
        context.pollEffect() shouldBe null
    }

    "Context pushEvent delegates to outer StateMachine pushEvent" {
        val b = State()
        val a = State(child = b)
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            localEffects[contexts.first().state as State] = event as Int
            transit(b, Unit)
        }
        val machine = StateMachine(a, transitionFunction)

        val ctx = machine.obtainContext()
        ctx.state shouldBe a

        ctx.pushEvent(13)
        machine.state shouldBe b
    }

    "Context pushEvent derives contexts from linked contexts" {
        var contextsCaptured: List<StateMachine.Context<*, *>>? = null

        val c = State()
        val b = State(child = c)
        val a = State(child = b)
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            contextsCaptured = contexts
            transit(root, Unit)
        }
        val machine = StateMachine(a, transitionFunction)
        val ctxA = machine.obtainContext()
        val ctxB = ctxA.digIntoField { it::child }!!
        val ctxC = ctxB.digIntoField { it::child }!!

        ctxC.pushEvent(13)

        contextsCaptured shouldBe listOf(ctxC, ctxB, ctxA)
    }

    "Context pollEffect delegates to StateMachine pollLocalEffect" {
        val state = State()
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            localEffects[contexts.first().state as State] = event as Int
            transit(root, Unit)
        }
        val machine = StateMachine(state, transitionFunction)
        val ctx = machine.obtainContext()

        machine.pushEvent(listOf(ctx), 13)
        ctx.pollEffect() shouldBe 13
        ctx.pollEffect() shouldBe null
    }

    "Context with creates new context with provided state and reuses delegates" {
        val b = State()
        val a = State(child = b)
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            localEffects[contexts.first().state as State] = event as Int
            transit(root, Unit)
        }
        val machine = StateMachine(a, transitionFunction)
        val ctxA = machine.obtainContext()
        val ctxB = ctxA.digIntoField { it::child }!!

        ctxB.state shouldBe b
        ctxB.pushEvent(13)
        ctxB.pollEffect() shouldBe 13

        ctxA shouldNotBe ctxB
    }

    "Context equals and hashCode consider state" {
        val state = State()
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            transit(root, Unit)
        }
        val machine = StateMachine(state, transitionFunction)
        val context = machine.obtainContext()

        context shouldBe context
        context.hashCode() shouldBe context.hashCode()
        context shouldNotBe null
        context shouldNotBe Any()

        val sameContext = machine.obtainContext()

        context shouldBe sameContext
        context.hashCode() shouldBe sameContext.hashCode()

        val otherState = State()
        val otherMachine = StateMachine(otherState, transitionFunction)
        val otherContext = otherMachine.obtainContext()
        context shouldNotBe otherContext
    }

    "Context digIntoIterable creates contexts with IndexPath and delegates" {
        val b = State()
        val c = State()
        val a = State(children = listOf(b, c))
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            localEffects[contexts.first().state as State] = event as Int
            transit(root, Unit)
        }
        val machine = StateMachine(a, transitionFunction)
        val ctxA = machine.obtainContext()
        val childContexts = ctxA.digIntoIterable { it::children }

        childContexts.size shouldBe 2
        childContexts[0].state shouldBe b
        childContexts[0].path shouldBe StateMachine.Context.IndexPath(a::children, 0)
        childContexts[1].state shouldBe c
        childContexts[1].path shouldBe StateMachine.Context.IndexPath(a::children, 1)

        childContexts[0].pushEvent(13)
        childContexts[0].pollEffect() shouldBe 13
        childContexts[0].pollEffect() shouldBe null
    }

    "Context digIntoMap creates contexts with IndexPath and delegates" {
        val b = State()
        val c = State()
        val a = State(childrenMap = mapOf(13 to b, 17 to c))
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            localEffects[contexts.first().state as State] = event as Int
            transit(root, Unit)
        }
        val machine = StateMachine(
            a,
            transitionFunction,
            nestedStatesAt = { (it as State).childrenMap.values },
        )
        val ctxA = machine.obtainContext()
        val childContexts = ctxA.digIntoMap { it::childrenMap }

        childContexts.size shouldBe 2
        childContexts[13]!!.state shouldBe b
        childContexts[13]!!.path shouldBe StateMachine.Context.IndexPath(a::childrenMap, 13)
        childContexts[17]!!.state shouldBe c
        childContexts[17]!!.path shouldBe StateMachine.Context.IndexPath(a::childrenMap, 17)

        childContexts[13]!!.pushEvent(19)
        childContexts[13]!!.pollEffect() shouldBe 19
        childContexts[13]!!.pollEffect() shouldBe null
    }

    "pushEvent throws IllegalArgumentException if a context state is not in stateTree" {
        val b = State()
        val a = State()
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            transit(b, Unit)
        }
        val machine = StateMachine(a, transitionFunction)
        val staleContext = machine.obtainContext()

        staleContext.pushEvent("event")

        shouldThrow<IllegalArgumentException> {
            machine.pushEvent(listOf(staleContext), "event")
        }
    }

    "Context throws IllegalArgumentException if state is not in stateTree" {
        val a = State()
        val transitionFunction = TransitionFunction.WithScope<State, Int, Unit> { contexts, root, event ->
            transit(root, Unit)
        }
        val machine = StateMachine(a, transitionFunction)
        val wrongState = State(child = State())

        shouldThrow<IllegalArgumentException> {
            machine.obtainContext().digIntoField { wrongState::child }
        }
    }
}) {

    class State(
        val child: State? = null,
        val children: Collection<State> = emptyList(),
        val childrenMap: Map<Int, State> = emptyMap(),
    ) : TypeSafeBroker.Key<Int>

}