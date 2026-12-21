---
name: Kotlin Snippets
author: Vortex Notepad examples
version: 1.0
description: Everyday Kotlin boilerplate. Each "##" heading below becomes an insertable snippet.
keys: -> ?: !!
---

# Kotlin Snippets

Install this file through **Plugin Manager › Install plugin…**, then insert snippets from the
Plugins palette (Ctrl+Shift+P or the puzzle-piece key).

## main function

```kotlin
fun main(args: Array<String>) {
    println("Hello, Vortex!")
}
```

## data class

```kotlin
data class Item(
    val id: Long,
    val name: String,
)
```

## when expression

```kotlin
when (value) {
    is String -> TODO()
    else -> TODO()
}
```

## coroutine launch

```kotlin
lifecycleScope.launch {
    val result = withContext(Dispatchers.IO) { TODO() }
}
```
