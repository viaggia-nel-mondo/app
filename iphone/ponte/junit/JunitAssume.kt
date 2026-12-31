package org.junit.Assume

/** Le prove che vogliono internet non partono: le salta chi copia i file. */
fun assumeTrue(v: Boolean) { if (!v) error("prova da saltare") }
fun assumeTrue(m: String?, v: Boolean) = assumeTrue(v)