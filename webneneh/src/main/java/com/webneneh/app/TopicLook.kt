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
        Topic.POLITICS -> R.string.topic_politics
    }

val Topic.color: Int
    get() = when (this) {
        Topic.ACCIDENT, Topic.SECURITY -> R.color.live
        Topic.CLOSURE, Topic.TRAFFIC -> R.color.road
        Topic.RECORD -> R.color.gold
        else -> R.color.accent
    }

val Topic.icon: Int
    get() = when (this) {
        Topic.ACCIDENT -> R.drawable.ic_accident
        Topic.CLOSURE -> R.drawable.ic_closure
        Topic.TRAFFIC -> R.drawable.ic_traffic
        Topic.SECURITY -> R.drawable.ic_security
        Topic.WEATHER -> R.drawable.ic_weather
        Topic.ECONOMY -> R.drawable.ic_economy
        Topic.RECORD -> R.drawable.ic_record
        Topic.SPORT -> R.drawable.ic_sport
        Topic.POLITICS -> R.drawable.ic_politics
    }
