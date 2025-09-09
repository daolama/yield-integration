package com.example.dto.yield

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "@type")
@JsonSubTypes(
    JsonSubTypes.Type(value = YieldPoolFieldsDex::class, name = "dex"),
    JsonSubTypes.Type(value = YieldPoolFieldsDAOLama::class, name = "YieldPoolFieldsDAOLama"), //name = "daolama" is not compiled
)
interface YieldPoolFields

@JsonIgnoreProperties(ignoreUnknown = true)
data class YieldPoolFieldsDex(
    val firstAsset: String,
    val secondAsset: String,
    // extra data, like fees, pool type, and so on.
) : YieldPoolFields

@JsonIgnoreProperties(ignoreUnknown = true)
data class YieldPoolFieldsDAOLama(
    val asset: String,
) : YieldPoolFields