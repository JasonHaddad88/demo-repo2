package com.webneneh.app

val Topic.label: Int
    get() = when (this) {
        Topic.ACCIDENT -> R.string.topic_accident
        Topic.CLOSURE -> R.string.topic_closure
        Topic.TRAFFIC -> R.string.topic_traffic
        Topic.SECURITY -> R.string.topic_security
        Topic.WEATHER -> R.string.topic_weather
        Topic.ECONOMY -> R.string.topic_economy
        Topic.RECORD -> R.string.topic_record
        Topic.SPORT -> R.string.topic_sport
    }

val Topic.color: Int
    get() = when (this) {
        Topic.ACCIDENT, Topic.SECURITY -> R.color.live
        Topic.CLOSURE, Topic.TRAFFIC -> R.color.road
        Topic.RECORD -> R.color.gold
        else -> R.color.accent
    }
