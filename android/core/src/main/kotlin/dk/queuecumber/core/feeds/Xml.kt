// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import java.io.ByteArrayInputStream
import javax.xml.parsers.SAXParser
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * A SAX parser that never loads anything from outside the document: no
 * external entities, no external DTD. SAX is on both the JVM and Android.
 */
internal object Xml {
    fun parser(namespaces: Boolean): SAXParser {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = namespaces
        factory.isValidating = false
        for (feature in listOf(
            "http://xml.org/sax/features/external-general-entities",
            "http://xml.org/sax/features/external-parameter-entities",
            "http://apache.org/xml/features/nonvalidating/load-external-dtd",
        )) {
            try {
                factory.setFeature(feature, false)
            } catch (_: Exception) {
                // Not every parser knows every feature; Android's never loads them.
            }
        }
        try {
            factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true)
        } catch (_: Exception) {
        }
        return factory.newSAXParser()
    }

    /** Parses [data] (any encoding its declaration names) with [handler]. */
    fun parse(data: ByteArray, handler: DefaultHandler, namespaces: Boolean) {
        val source = InputSource(ByteArrayInputStream(data))
        parser(namespaces).parse(source, handler)
    }
}
