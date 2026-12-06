package com.buginmyhead.tools.kotlin

import com.buginmyhead.tools.kotlin.statemachine.StateMachine
import com.buginmyhead.tools.kotlin.statemachine.TransitionFunction
import com.buginmyhead.tools.kotlin.statemachine.TypeSafeBroker
import com.buginmyhead.tools.kotlin.statemachine.browseFields
import com.buginmyhead.tools.kotlin.statemachine.browseIterables
import com.buginmyhead.tools.kotlin.statemachine.browseMaps
import io.kotest.core.spec.style.FreeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe

internal class MemberPropertyBrowserTest : FreeSpec({
    val child19 = Node(value = 19)
    val child23 = Node(value = 23)
    val child29 = Node(value = 29)
    val child31 = Node(value = 31)
    val childNode = Node(
        value = 17,
        children = listOf(child19, null, child23),
        stringToChild = mapOf(
            "twenty-nine" to child29,
            "null" to null,
            "thirty-one" to child31,
        ),
    )
    val root = Node(
        value = 13,
        child = childNode,
        children = null,
        stringToChild = null,
    )
    val stateMachine = StateMachine(
        initialState = root,
        transitionFunction = TransitionFunction.WithScope<Node, Unit, Unit> { _, state, _ ->
            transit(state, Unit)
        },
    )
    val rootContext = stateMachine.obtainContext()
    val childContext = StateMachine.Context(
        stateMachine = stateMachine,
        path = StateMachine.Context.FieldPath(Node::child),
        state = childNode,
    )

    "browseFields collects contexts of non-null field properties" {
        val rootFields = rootContext.browseFields()

        rootFields.map { it.state to it.path } shouldContainExactlyInAnyOrder listOf(
            childNode to StateMachine.Context.FieldPath(Node::child),
        )
        rootFields.forEach { it.stateMachine shouldBe stateMachine }
        childContext.browseFields().shouldBeEmpty()
    }

    "browseIterables collects contexts of non-null iterable property elements" {
        rootContext.browseIterables().shouldBeEmpty()

        val childIterables = childContext.browseIterables()

        childIterables.map { it.state to it.path } shouldContainExactlyInAnyOrder listOf(
            child19 to StateMachine.Context.IndexPath(Node::children, 0),
            child23 to StateMachine.Context.IndexPath(Node::children, 2),
        )
        childIterables.forEach { it.stateMachine shouldBe stateMachine }
    }

    "browseMaps collects contexts of non-null map property values" {
        rootContext.browseMaps().shouldBeEmpty()

        val childMaps = childContext.browseMaps()

        childMaps.map { it.state to it.path } shouldContainExactlyInAnyOrder listOf(
            child29 to StateMachine.Context.IndexPath(Node::stringToChild, "twenty-nine"),
            child31 to StateMachine.Context.IndexPath(Node::stringToChild, "thirty-one"),
        )
        childMaps.forEach { it.stateMachine shouldBe stateMachine }
    }

}) {

    data class Node(
        val value: Int,
        val child: Node? = null,
        val children: List<Node?>? = emptyList(),
        val stringToChild: Map<String, Node?>? = emptyMap(),
    ) : TypeSafeBroker.Key<Unit>

}