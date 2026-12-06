@file:JvmName("MemberPropertyBrowser")

package com.buginmyhead.tools.kotlin.statemachine

import kotlin.reflect.KProperty1
import kotlin.reflect.full.isSubclassOf
import kotlin.reflect.full.memberProperties
import kotlin.reflect.jvm.jvmErasure

fun StateMachine.Context<*, *>.browseFields(): Collection<StateMachine.Context<*, *>> =
    state::class.memberProperties
        .filter { it.returnType.jvmErasure.isSubclassOf(TypeSafeBroker.Key::class) }
        .filterIsInstance<KProperty1<Any, TypeSafeBroker.Key<*>?>>()
        .mapNotNull { property -> property.get(state)?.let { nestedState -> property to nestedState } }
        .map { (property, nestedState) ->
            StateMachine.Context(
                stateMachine,
                StateMachine.Context.FieldPath(property),
                nestedState
            )
        }

fun StateMachine.Context<*, *>.browseIterables(): Collection<StateMachine.Context<*, *>> =
    state::class.memberProperties
        .filter {
            it.returnType.jvmErasure.isSubclassOf(Iterable::class)
                    && it.returnType.arguments[0].type?.jvmErasure?.isSubclassOf(TypeSafeBroker.Key::class) == true
        }
        .filterIsInstance<KProperty1<Any, Iterable<TypeSafeBroker.Key<*>?>?>>()
        .mapNotNull { property -> property.get(state)?.let { list -> property to list } }
        .flatMap { (property, list) ->
            list.mapIndexedNotNull { index, nestedState ->
                nestedState ?: return@mapIndexedNotNull null
                StateMachine.Context(
                    stateMachine,
                    StateMachine.Context.IndexPath(property, index),
                    nestedState
                )
            }
        }

fun StateMachine.Context<*, *>.browseMaps(): Collection<StateMachine.Context<*, *>> =
    state::class.memberProperties
        .filter {
            it.returnType.jvmErasure.isSubclassOf(Map::class)
                    && it.returnType.arguments[1].type?.jvmErasure?.isSubclassOf(TypeSafeBroker.Key::class) == true
        }
        .filterIsInstance<KProperty1<Any, Map<*, TypeSafeBroker.Key<*>?>?>>()
        .mapNotNull { property -> property.get(state)?.let { map -> property to map } }
        .flatMap { (property, map) ->
            map.mapNotNull { (key, nestedState) ->
                nestedState ?: return@mapNotNull null
                StateMachine.Context(
                    stateMachine,
                    StateMachine.Context.IndexPath(property, key),
                    nestedState
                )
            }
        }