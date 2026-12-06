/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.internal.sidecar;

import com.humanfactor.emf.partitioning.internal.IdList;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EDataType;
import org.eclipse.emf.ecore.EPackage;

import org.eclipse.emf.ecore.impl.EPackageImpl;

/**
 * <!-- begin-user-doc -->
 * The <b>Package</b> for the model.
 * It contains accessors for the meta objects to represent
 * <ul>
 *   <li>each class,</li>
 *   <li>each feature of each class,</li>
 *   <li>each operation of each class,</li>
 *   <li>each enum,</li>
 *   <li>and each data type</li>
 * </ul>
 * <!-- end-user-doc -->
 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarFactory
 * @model kind="package"
 * @generated
 */
public class SidecarPackage extends EPackageImpl {
	/**
	 * The package name.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public static final String eNAME = "sidecar";

	/**
	 * The package namespace URI.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public static final String eNS_URI = "http://humanfactor.com/emf/partitioning/sidecar/1.0";

	/**
	 * The package namespace name.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public static final String eNS_PREFIX = "sidecar";

	/**
	 * The singleton instance of the package.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public static final SidecarPackage eINSTANCE = com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage.init();

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry <em>Entry</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getSidecarEntry()
	 * @generated
	 */
	public static final int SIDECAR_ENTRY = 0;

	/**
	 * The feature id for the '<em><b>Partition</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int SIDECAR_ENTRY__PARTITION = 0;

	/**
	 * The number of structural features of the '<em>Entry</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int SIDECAR_ENTRY_FEATURE_COUNT = 1;

	/**
	 * The number of operations of the '<em>Entry</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int SIDECAR_ENTRY_OPERATION_COUNT = 0;

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.sidecar.CatalogEntry <em>Catalog Entry</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.CatalogEntry
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getCatalogEntry()
	 * @generated
	 */
	public static final int CATALOG_ENTRY = 1;

	/**
	 * The feature id for the '<em><b>Partition</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int CATALOG_ENTRY__PARTITION = SIDECAR_ENTRY__PARTITION;

	/**
	 * The feature id for the '<em><b>Model</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int CATALOG_ENTRY__MODEL = SIDECAR_ENTRY_FEATURE_COUNT + 0;

	/**
	 * The number of structural features of the '<em>Catalog Entry</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int CATALOG_ENTRY_FEATURE_COUNT = SIDECAR_ENTRY_FEATURE_COUNT + 1;

	/**
	 * The number of operations of the '<em>Catalog Entry</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int CATALOG_ENTRY_OPERATION_COUNT = SIDECAR_ENTRY_OPERATION_COUNT + 0;

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.sidecar.ReferenceEntry <em>Reference Entry</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.ReferenceEntry
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getReferenceEntry()
	 * @generated
	 */
	public static final int REFERENCE_ENTRY = 2;

	/**
	 * The feature id for the '<em><b>Partition</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int REFERENCE_ENTRY__PARTITION = SIDECAR_ENTRY__PARTITION;

	/**
	 * The feature id for the '<em><b>Targets</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int REFERENCE_ENTRY__TARGETS = SIDECAR_ENTRY_FEATURE_COUNT + 0;

	/**
	 * The number of structural features of the '<em>Reference Entry</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int REFERENCE_ENTRY_FEATURE_COUNT = SIDECAR_ENTRY_FEATURE_COUNT + 1;

	/**
	 * The number of operations of the '<em>Reference Entry</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int REFERENCE_ENTRY_OPERATION_COUNT = SIDECAR_ENTRY_OPERATION_COUNT + 0;

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.sidecar.LocationEntry <em>Location Entry</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.LocationEntry
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getLocationEntry()
	 * @generated
	 */
	public static final int LOCATION_ENTRY = 3;

	/**
	 * The feature id for the '<em><b>Partition</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int LOCATION_ENTRY__PARTITION = SIDECAR_ENTRY__PARTITION;

	/**
	 * The feature id for the '<em><b>Objects</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int LOCATION_ENTRY__OBJECTS = SIDECAR_ENTRY_FEATURE_COUNT + 0;

	/**
	 * The number of structural features of the '<em>Location Entry</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int LOCATION_ENTRY_FEATURE_COUNT = SIDECAR_ENTRY_FEATURE_COUNT + 1;

	/**
	 * The number of operations of the '<em>Location Entry</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int LOCATION_ENTRY_OPERATION_COUNT = SIDECAR_ENTRY_OPERATION_COUNT + 0;

	/**
	 * The meta object id for the '<em>Id List</em>' data type.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.IdList
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getIdList()
	 * @generated
	 */
	public static final int ID_LIST = 4;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass sidecarEntryEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass catalogEntryEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass referenceEntryEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass locationEntryEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EDataType idListEDataType = null;

	/**
	 * Creates an instance of the model <b>Package</b>, registered with
	 * {@link org.eclipse.emf.ecore.EPackage.Registry EPackage.Registry} by the package
	 * package URI value.
	 * <p>Note: the correct way to create the package is via the static
	 * factory method {@link #init init()}, which also performs
	 * initialization of the package, or returns the registered package,
	 * if one already exists.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see org.eclipse.emf.ecore.EPackage.Registry
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#eNS_URI
	 * @see #init()
	 * @generated
	 */
	private SidecarPackage() {
		super(eNS_URI, SidecarFactory.eINSTANCE);
	}
	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private static boolean isInited = false;

	/**
	 * Creates, registers, and initializes the <b>Package</b> for this model, and for any others upon which it depends.
	 *
	 * <p>This method is used to initialize {@link SidecarPackage#eINSTANCE} when that field is accessed.
	 * Clients should not invoke it directly. Instead, they should simply access that field to obtain the package.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #eNS_URI
	 * @see #createPackageContents()
	 * @see #initializePackageContents()
	 * @generated
	 */
	public static SidecarPackage init() {
		if (isInited) return (SidecarPackage)EPackage.Registry.INSTANCE.getEPackage(SidecarPackage.eNS_URI);

		// Obtain or create and register package
		Object registeredSidecarPackage = EPackage.Registry.INSTANCE.get(eNS_URI);
		SidecarPackage theSidecarPackage = registeredSidecarPackage instanceof SidecarPackage ? (SidecarPackage)registeredSidecarPackage : new SidecarPackage();

		isInited = true;

		// Create package meta-data objects
		theSidecarPackage.createPackageContents();

		// Initialize created meta-data
		theSidecarPackage.initializePackageContents();

		// Mark meta-data to indicate it can't be changed
		theSidecarPackage.freeze();

		// Update the registry and return the package
		EPackage.Registry.INSTANCE.put(SidecarPackage.eNS_URI, theSidecarPackage);
		return theSidecarPackage;
	}


	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry <em>Entry</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Entry</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry
	 * @generated
	 */
	public EClass getSidecarEntry() {
		return sidecarEntryEClass;
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry#getPartition <em>Partition</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Partition</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry#getPartition()
	 * @see #getSidecarEntry()
	 * @generated
	 */
	public EAttribute getSidecarEntry_Partition() {
		return (EAttribute)sidecarEntryEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.sidecar.CatalogEntry <em>Catalog Entry</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Catalog Entry</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.CatalogEntry
	 * @generated
	 */
	public EClass getCatalogEntry() {
		return catalogEntryEClass;
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.sidecar.CatalogEntry#getModel <em>Model</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Model</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.CatalogEntry#getModel()
	 * @see #getCatalogEntry()
	 * @generated
	 */
	public EAttribute getCatalogEntry_Model() {
		return (EAttribute)catalogEntryEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.sidecar.ReferenceEntry <em>Reference Entry</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Reference Entry</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.ReferenceEntry
	 * @generated
	 */
	public EClass getReferenceEntry() {
		return referenceEntryEClass;
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.sidecar.ReferenceEntry#getTargets <em>Targets</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Targets</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.ReferenceEntry#getTargets()
	 * @see #getReferenceEntry()
	 * @generated
	 */
	public EAttribute getReferenceEntry_Targets() {
		return (EAttribute)referenceEntryEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.sidecar.LocationEntry <em>Location Entry</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Location Entry</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.LocationEntry
	 * @generated
	 */
	public EClass getLocationEntry() {
		return locationEntryEClass;
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.sidecar.LocationEntry#getObjects <em>Objects</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Objects</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.sidecar.LocationEntry#getObjects()
	 * @see #getLocationEntry()
	 * @generated
	 */
	public EAttribute getLocationEntry_Objects() {
		return (EAttribute)locationEntryEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for data type '{@link com.humanfactor.emf.partitioning.internal.IdList <em>Id List</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for data type '<em>Id List</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.IdList
	 * @model instanceClass="com.humanfactor.emf.partitioning.internal.IdList"
	 * @generated
	 */
	public EDataType getIdList() {
		return idListEDataType;
	}

	/**
	 * Returns the factory that creates the instances of the model.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the factory that creates the instances of the model.
	 * @generated
	 */
	public SidecarFactory getSidecarFactory() {
		return (SidecarFactory)getEFactoryInstance();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private boolean isCreated = false;

	/**
	 * Creates the meta-model objects for the package.  This method is
	 * guarded to have no affect on any invocation but its first.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public void createPackageContents() {
		if (isCreated) return;
		isCreated = true;

		// Create classes and their features
		sidecarEntryEClass = createEClass(SIDECAR_ENTRY);
		createEAttribute(sidecarEntryEClass, SIDECAR_ENTRY__PARTITION);

		catalogEntryEClass = createEClass(CATALOG_ENTRY);
		createEAttribute(catalogEntryEClass, CATALOG_ENTRY__MODEL);

		referenceEntryEClass = createEClass(REFERENCE_ENTRY);
		createEAttribute(referenceEntryEClass, REFERENCE_ENTRY__TARGETS);

		locationEntryEClass = createEClass(LOCATION_ENTRY);
		createEAttribute(locationEntryEClass, LOCATION_ENTRY__OBJECTS);

		// Create data types
		idListEDataType = createEDataType(ID_LIST);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private boolean isInitialized = false;

	/**
	 * Complete the initialization of the package and its meta-model.  This
	 * method is guarded to have no affect on any invocation but its first.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public void initializePackageContents() {
		if (isInitialized) return;
		isInitialized = true;

		// Initialize package
		setName(eNAME);
		setNsPrefix(eNS_PREFIX);
		setNsURI(eNS_URI);

		// Create type parameters

		// Set bounds for type parameters

		// Add supertypes to classes
		catalogEntryEClass.getESuperTypes().add(this.getSidecarEntry());
		referenceEntryEClass.getESuperTypes().add(this.getSidecarEntry());
		locationEntryEClass.getESuperTypes().add(this.getSidecarEntry());

		// Initialize classes, features, and operations; add parameters
		initEClass(sidecarEntryEClass, SidecarEntry.class, "SidecarEntry", IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEAttribute(getSidecarEntry_Partition(), ecorePackage.getEString(), "partition", null, 1, 1, SidecarEntry.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		initEClass(catalogEntryEClass, CatalogEntry.class, "CatalogEntry", !IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEAttribute(getCatalogEntry_Model(), ecorePackage.getEString(), "model", null, 1, 1, CatalogEntry.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		initEClass(referenceEntryEClass, ReferenceEntry.class, "ReferenceEntry", !IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEAttribute(getReferenceEntry_Targets(), this.getIdList(), "targets", null, 1, 1, ReferenceEntry.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		initEClass(locationEntryEClass, LocationEntry.class, "LocationEntry", !IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEAttribute(getLocationEntry_Objects(), this.getIdList(), "objects", null, 1, 1, LocationEntry.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		// Initialize data types
		initEDataType(idListEDataType, IdList.class, "IdList", IS_SERIALIZABLE, !IS_GENERATED_INSTANCE_CLASS);

		// Create resource
		createResource(eNS_URI);
	}

	/**
	 * <!-- begin-user-doc -->
	 * Defines literals for the meta objects that represent
	 * <ul>
	 *   <li>each class,</li>
	 *   <li>each feature of each class,</li>
	 *   <li>each operation of each class,</li>
	 *   <li>each enum,</li>
	 *   <li>and each data type</li>
	 * </ul>
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public interface Literals {
		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry <em>Entry</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry
		 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getSidecarEntry()
		 * @generated
		 */
		public static final EClass SIDECAR_ENTRY = eINSTANCE.getSidecarEntry();

		/**
		 * The meta object literal for the '<em><b>Partition</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute SIDECAR_ENTRY__PARTITION = eINSTANCE.getSidecarEntry_Partition();

		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.sidecar.CatalogEntry <em>Catalog Entry</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.sidecar.CatalogEntry
		 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getCatalogEntry()
		 * @generated
		 */
		public static final EClass CATALOG_ENTRY = eINSTANCE.getCatalogEntry();

		/**
		 * The meta object literal for the '<em><b>Model</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute CATALOG_ENTRY__MODEL = eINSTANCE.getCatalogEntry_Model();

		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.sidecar.ReferenceEntry <em>Reference Entry</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.sidecar.ReferenceEntry
		 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getReferenceEntry()
		 * @generated
		 */
		public static final EClass REFERENCE_ENTRY = eINSTANCE.getReferenceEntry();

		/**
		 * The meta object literal for the '<em><b>Targets</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute REFERENCE_ENTRY__TARGETS = eINSTANCE.getReferenceEntry_Targets();

		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.sidecar.LocationEntry <em>Location Entry</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.sidecar.LocationEntry
		 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getLocationEntry()
		 * @generated
		 */
		public static final EClass LOCATION_ENTRY = eINSTANCE.getLocationEntry();

		/**
		 * The meta object literal for the '<em><b>Objects</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute LOCATION_ENTRY__OBJECTS = eINSTANCE.getLocationEntry_Objects();

		/**
		 * The meta object literal for the '<em>Id List</em>' data type.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.IdList
		 * @see com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage#getIdList()
		 * @generated
		 */
		public static final EDataType ID_LIST = eINSTANCE.getIdList();

	}

} //SidecarPackage
