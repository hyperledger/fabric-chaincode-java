/*
 * Copyright 2019 IBM All Rights Reserved.
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package org.hyperledger.fabric.shim.impl;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hyperledger.fabric.protos.peer.ChaincodeMessage.Type.GET_STATE;
import static org.hyperledger.fabric.protos.peer.ChaincodeMessage.Type.GET_STATE_BY_RANGE;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import java.util.List;
import org.hyperledger.fabric.protos.peer.ChaincodeMessage;
import org.hyperledger.fabric.protos.peer.GetState;
import org.hyperledger.fabric.protos.peer.GetStateByRange;
import org.hyperledger.fabric.protos.peer.QueryResponse;
import org.hyperledger.fabric.shim.ledger.KeyValue;
import org.hyperledger.fabric.shim.ledger.QueryResultsIterator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

final class InvocationStubImplTest {

    private final String channelId = "mychannel";
    private final String txId = "0xCAFEBABE";
    private final String simpleKeyStartNamespace = new String(Character.toChars(0x000001));

    @Nested
    final class GetStateByRangeTests {

        private InvocationStubImpl stubImpl;
        private ArgumentCaptor<ChaincodeMessage> chaincodeMessageCaptor;
        private ChaincodeInvocationTask mockHandler;

        @BeforeEach
        void beforeEach() throws Exception {
            final ChaincodeMessage mockMessage =
                    ChaincodeMessageFactory.newGetStateEventMessage(channelId, txId, "", "key");
            mockHandler = mock(ChaincodeInvocationTask.class);
            final ByteString mockString = QueryResponse.newBuilder().build().toByteString();

            chaincodeMessageCaptor = ArgumentCaptor.forClass(ChaincodeMessage.class);

            when(mockHandler.invoke(any())).thenReturn(mockString);
            stubImpl = new InvocationStubImpl(mockMessage, mockHandler);
        }

        @Test
        void regular() throws InvalidProtocolBufferException {
            final QueryResultsIterator<KeyValue> qri = stubImpl.getStateByRange("Aardvark", "Zebra");

            verify(mockHandler).invoke(chaincodeMessageCaptor.capture());
            assertThat(qri).isNotNull();

            final ChaincodeMessage msg = chaincodeMessageCaptor.getValue();
            assertThat(msg.getTxid()).isEqualTo("0xCAFEBABE");
            assertThat(msg.getType()).isEqualTo(GET_STATE_BY_RANGE);

            final GetStateByRange range = GetStateByRange.parseFrom(msg.getPayload());
            assertThat(range.getStartKey()).isEqualTo("Aardvark");
            assertThat(range.getEndKey()).isEqualTo("Zebra");
        }

        @Test
        void nullvalues() throws InvalidProtocolBufferException {
            final QueryResultsIterator<KeyValue> qri = stubImpl.getStateByRange(null, null);

            verify(mockHandler).invoke(chaincodeMessageCaptor.capture());
            assertThat(qri).isNotNull();

            final ChaincodeMessage msg = chaincodeMessageCaptor.getValue();
            assertThat(msg.getTxid()).isEqualTo("0xCAFEBABE");
            assertThat(msg.getType()).isEqualTo(GET_STATE_BY_RANGE);

            final GetStateByRange range = GetStateByRange.parseFrom(msg.getPayload());

            assertThat(range.getStartKey()).isEqualTo(simpleKeyStartNamespace);
            assertThat(range.getEndKey()).isEqualTo("");
        }

        @Test
        void unbounded() throws InvalidProtocolBufferException {
            final QueryResultsIterator<KeyValue> qri = stubImpl.getStateByRange("", "");

            verify(mockHandler).invoke(chaincodeMessageCaptor.capture());
            assertThat(qri).isNotNull();

            final ChaincodeMessage msg = chaincodeMessageCaptor.getValue();
            assertThat(msg.getTxid()).isEqualTo("0xCAFEBABE");
            assertThat(msg.getType()).isEqualTo(GET_STATE_BY_RANGE);

            final GetStateByRange range = GetStateByRange.parseFrom(msg.getPayload());

            assertThat(range.getStartKey()).isEqualTo(simpleKeyStartNamespace);
            assertThat(range.getEndKey()).isEqualTo("");
        }

        @Test
        void simplekeys() {
            assertThatThrownBy(() -> {
                        final QueryResultsIterator<KeyValue> qri =
                                stubImpl.getStateByRange(new String(Character.toChars(Character.MIN_CODE_POINT)), "");
                    })
                    .hasMessageContaining("not allowed");
        }
    }

    @Nested
    final class GetMultipleTests {

        private static final String MISSING_KEY = "missing";

        private InvocationStubImpl stubImpl;

        @BeforeEach
        void beforeEach() throws Exception {
            final ChaincodeInvocationTask mockHandler = mock(ChaincodeInvocationTask.class);
            when(mockHandler.invoke(any())).thenAnswer(invocation -> getState(invocation.getArgument(0)));
            stubImpl = new InvocationStubImpl(
                    ChaincodeMessageFactory.newGetStateEventMessage(channelId, txId, "", "key"), mockHandler);
        }

        /** Answers like the peer, which sends an empty payload for a key that does not exist. */
        private ByteString getState(final ChaincodeMessage message) throws InvalidProtocolBufferException {
            assertThat(message.getType()).isEqualTo(GET_STATE);
            final GetState request = GetState.parseFrom(message.getPayload());
            return MISSING_KEY.equals(request.getKey())
                    ? ByteString.EMPTY
                    : ByteString.copyFromUtf8(request.getCollection() + ":" + request.getKey());
        }

        @Test
        void statesAreInKeyOrder() {
            final List<byte[]> values = stubImpl.getMultipleStates("b", MISSING_KEY, "a", "b");

            assertThat(values)
                    .containsExactly(":b".getBytes(UTF_8), new byte[0], ":a".getBytes(UTF_8), ":b".getBytes(UTF_8));
        }

        @Test
        void privateDataIsInKeyOrder() {
            final List<byte[]> values = stubImpl.getMultiplePrivateData("collection", "b", MISSING_KEY, "a");

            assertThat(values)
                    .containsExactly("collection:b".getBytes(UTF_8), new byte[0], "collection:a".getBytes(UTF_8));
        }

        @Test
        void noKeys() {
            assertThat(stubImpl.getMultipleStates()).isEmpty();
            assertThat(stubImpl.getMultiplePrivateData("collection")).isEmpty();
        }

        @Test
        void privateDataNeedsCollection() {
            assertThatThrownBy(() -> stubImpl.getMultiplePrivateData("", "key"))
                    .hasMessageContaining("collection must not be an empty string");
        }
    }
}
