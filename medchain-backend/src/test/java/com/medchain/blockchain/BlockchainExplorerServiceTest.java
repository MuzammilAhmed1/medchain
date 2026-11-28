package com.medchain.blockchain;

import com.medchain.batch.BatchRepository;
import com.medchain.batch.BatchStatus;
import com.medchain.batch.MedicineBatch;
import com.medchain.blockchain.dto.BatchCustodyTimelineDto;
import com.medchain.org.OrgType;
import com.medchain.org.Organization;
import com.medchain.transfer.Transfer;
import com.medchain.transfer.TransferRepository;
import com.medchain.transfer.TransferStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BlockchainExplorerServiceTest {

    @Mock
    private BlockchainEventRepository blockchainEventRepository;
    @Mock
    private BatchRepository batchRepository;
    @Mock
    private TransferRepository transferRepository;

    @InjectMocks
    private BlockchainExplorerService explorerService;

    @Test
    void multiHopTimelinePreservesDistinctTxHashesPerHop() {
        Organization mfg = Organization.builder().id(UUID.randomUUID()).name("Apex Pharma").type(OrgType.MANUFACTURER).build();
        Organization dist = Organization.builder().id(UUID.randomUUID()).name("LogiMed").type(OrgType.DISTRIBUTOR).build();
        Organization pharm = Organization.builder().id(UUID.randomUUID()).name("City Pharmacy").type(OrgType.PHARMACY).build();

        MedicineBatch batch = MedicineBatch.builder()
                .id("MC-2026-00010")
                .medicineName("Amoxicillin")
                .manufacturer(mfg)
                .currentOwner(pharm)
                .quantity(200)
                .status(BatchStatus.RECEIVED)
                .createdAt(Instant.parse("2026-01-01T00:00:00Z"))
                .build();

        Transfer hop1 = Transfer.builder()
                .id(UUID.randomUUID())
                .batch(batch)
                .fromOrg(mfg)
                .toOrg(dist)
                .status(TransferStatus.RECEIVED)
                .initiatedAt(Instant.parse("2026-01-02T00:00:00Z"))
                .receivedAt(Instant.parse("2026-01-03T00:00:00Z"))
                .build();

        Transfer hop2 = Transfer.builder()
                .id(UUID.randomUUID())
                .batch(batch)
                .fromOrg(dist)
                .toOrg(pharm)
                .status(TransferStatus.RECEIVED)
                .initiatedAt(Instant.parse("2026-01-04T00:00:00Z"))
                .receivedAt(Instant.parse("2026-01-05T00:00:00Z"))
                .build();

        BlockchainEvent evCreated = BlockchainEvent.builder().type(BlockchainEventType.BATCH_CREATED).txHash("0xcreated").blockNumber(1L).timestamp(Instant.parse("2026-01-01T00:00:00Z")).build();
        BlockchainEvent evInit1 = BlockchainEvent.builder().type(BlockchainEventType.TRANSFER_INITIATED).txHash("0xinit1").blockNumber(2L).timestamp(Instant.parse("2026-01-02T00:00:00Z")).build();
        BlockchainEvent evRecv1 = BlockchainEvent.builder().type(BlockchainEventType.TRANSFER_RECEIVED).txHash("0xrecv1").blockNumber(3L).timestamp(Instant.parse("2026-01-03T00:00:00Z")).build();
        BlockchainEvent evInit2 = BlockchainEvent.builder().type(BlockchainEventType.TRANSFER_INITIATED).txHash("0xinit2").blockNumber(4L).timestamp(Instant.parse("2026-01-04T00:00:00Z")).build();
        BlockchainEvent evRecv2 = BlockchainEvent.builder().type(BlockchainEventType.TRANSFER_RECEIVED).txHash("0xrecv2").blockNumber(5L).timestamp(Instant.parse("2026-01-05T00:00:00Z")).build();

        when(batchRepository.findById("MC-2026-00010")).thenReturn(Optional.of(batch));
        when(blockchainEventRepository.findAllByBatchOrderByTimestampAsc(batch))
                .thenReturn(List.of(evCreated, evInit1, evRecv1, evInit2, evRecv2));
        when(transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch)).thenReturn(List.of(hop1, hop2));

        BatchCustodyTimelineDto timeline = explorerService.getBatchCustodyTimeline("MC-2026-00010");

        assertThat(timeline.getTimeline()).hasSize(5);
        assertThat(timeline.getTimeline().get(0).getTxHash()).isEqualTo("0xcreated");
        assertThat(timeline.getTimeline().get(1).getTxHash()).isEqualTo("0xinit1");
        assertThat(timeline.getTimeline().get(2).getTxHash()).isEqualTo("0xrecv1");
        assertThat(timeline.getTimeline().get(3).getTxHash()).isEqualTo("0xinit2");
        assertThat(timeline.getTimeline().get(4).getTxHash()).isEqualTo("0xrecv2");
    }
}
