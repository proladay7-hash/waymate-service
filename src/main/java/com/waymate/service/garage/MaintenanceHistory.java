package com.waymate.service.garage;

import com.waymate.service.common.BaseModel;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

@Entity
@Table(name = "maintenance_histories")
@Getter
@Setter
@ToString(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class MaintenanceHistory extends BaseModel {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "name")
    private String name;

    @Column(name = "total")
    private Double total;

    @Column(name = "location")
    private String location;

    @OneToMany(mappedBy = "maintenanceHistory", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt")
    @ToString.Exclude
    @Builder.Default
    private List<Maintenance> maintenances = new ArrayList<>();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vehicle_id", updatable = false)
    @ToString.Exclude
    private Vehicle vehicle;

    /** Sets both sides of the relation; only the side of the item is stored. */
    public void addMaintenance(Maintenance maintenance) {
        maintenance.setMaintenanceHistory(this);
        maintenances.add(maintenance);
    }
}
