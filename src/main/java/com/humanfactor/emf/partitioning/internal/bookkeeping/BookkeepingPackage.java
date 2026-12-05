/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.internal.bookkeeping;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;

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
 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingFactory
 * @model kind="package"
 * @generated
 */
public class BookkeepingPackage extends EPackageImpl {
	/**
	 * The package name.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public static final String eNAME = "bookkeeping";

	/**
	 * The package namespace URI.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public static final String eNS_URI = "http://humanfactor.com/emf/partitioning/bookkeeping/1.0";

	/**
	 * The package namespace name.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public static final String eNS_PREFIX = "bookkeeping";

	/**
	 * The singleton instance of the package.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public static final BookkeepingPackage eINSTANCE = com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage.init();

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping <em>Bookkeeping</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getBookkeeping()
	 * @generated
	 */
	public static final int BOOKKEEPING = 0;

	/**
	 * The feature id for the '<em><b>Records</b></em>' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int BOOKKEEPING__RECORDS = 0;

	/**
	 * The feature id for the '<em><b>Registered</b></em>' reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int BOOKKEEPING__REGISTERED = 1;

	/**
	 * The feature id for the '<em><b>Held For Operation</b></em>' reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int BOOKKEEPING__HELD_FOR_OPERATION = 2;

	/**
	 * The feature id for the '<em><b>Operations</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int BOOKKEEPING__OPERATIONS = 3;

	/**
	 * The feature id for the '<em><b>Suspensions</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int BOOKKEEPING__SUSPENSIONS = 4;

	/**
	 * The number of structural features of the '<em>Bookkeeping</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int BOOKKEEPING_FEATURE_COUNT = 5;

	/**
	 * The number of operations of the '<em>Bookkeeping</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int BOOKKEEPING_OPERATION_COUNT = 0;

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Models <em>Models</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Models
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getModels()
	 * @generated
	 */
	public static final int MODELS = 1;

	/**
	 * The feature id for the '<em><b>Models</b></em>' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int MODELS__MODELS = 0;

	/**
	 * The number of structural features of the '<em>Models</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int MODELS_FEATURE_COUNT = 1;

	/**
	 * The number of operations of the '<em>Models</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int MODELS_OPERATION_COUNT = 0;

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model <em>Model</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Model
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getModel()
	 * @generated
	 */
	public static final int MODEL = 2;

	/**
	 * The feature id for the '<em><b>Id</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int MODEL__ID = 0;

	/**
	 * The feature id for the '<em><b>Root</b></em>' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int MODEL__ROOT = 1;

	/**
	 * The feature id for the '<em><b>Partitions</b></em>' reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int MODEL__PARTITIONS = 2;

	/**
	 * The number of structural features of the '<em>Model</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int MODEL_FEATURE_COUNT = 3;

	/**
	 * The number of operations of the '<em>Model</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int MODEL_OPERATION_COUNT = 0;

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord <em>Partition Record</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord()
	 * @generated
	 */
	public static final int PARTITION_RECORD = 3;

	/**
	 * The feature id for the '<em><b>Id</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__ID = 0;

	/**
	 * The feature id for the '<em><b>Partition</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__PARTITION = 1;

	/**
	 * The feature id for the '<em><b>Keyed Root</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__KEYED_ROOT = 2;

	/**
	 * The feature id for the '<em><b>Model</b></em>' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__MODEL = 3;

	/**
	 * The feature id for the '<em><b>State</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__STATE = 4;

	/**
	 * The feature id for the '<em><b>Root</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__ROOT = 5;

	/**
	 * The feature id for the '<em><b>Store Token</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__STORE_TOKEN = 6;

	/**
	 * The feature id for the '<em><b>Version</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__VERSION = 7;

	/**
	 * The feature id for the '<em><b>Pinned</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__PINNED = 8;

	/**
	 * The feature id for the '<em><b>Holds</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__HOLDS = 9;

	/**
	 * The feature id for the '<em><b>Contained In</b></em>' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__CONTAINED_IN = 10;

	/**
	 * The feature id for the '<em><b>Contains</b></em>' reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD__CONTAINS = 11;

	/**
	 * The number of structural features of the '<em>Partition Record</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD_FEATURE_COUNT = 12;

	/**
	 * The number of operations of the '<em>Partition Record</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int PARTITION_RECORD_OPERATION_COUNT = 0;

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.DeleteQueue <em>Delete Queue</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.DeleteQueue
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getDeleteQueue()
	 * @generated
	 */
	public static final int DELETE_QUEUE = 4;

	/**
	 * The feature id for the '<em><b>Deletes</b></em>' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int DELETE_QUEUE__DELETES = 0;

	/**
	 * The number of structural features of the '<em>Delete Queue</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int DELETE_QUEUE_FEATURE_COUNT = 1;

	/**
	 * The number of operations of the '<em>Delete Queue</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int DELETE_QUEUE_OPERATION_COUNT = 0;

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete <em>Queued Delete</em>}' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete()
	 * @generated
	 */
	public static final int QUEUED_DELETE = 5;

	/**
	 * The feature id for the '<em><b>Uri</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE__URI = 0;

	/**
	 * The feature id for the '<em><b>Partition Id</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE__PARTITION_ID = 1;

	/**
	 * The feature id for the '<em><b>Model Id</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE__MODEL_ID = 2;

	/**
	 * The feature id for the '<em><b>Token</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE__TOKEN = 3;

	/**
	 * The feature id for the '<em><b>Checked</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE__CHECKED = 4;

	/**
	 * The feature id for the '<em><b>Merged Into</b></em>' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE__MERGED_INTO = 5;

	/**
	 * The feature id for the '<em><b>Targets</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE__TARGETS = 6;

	/**
	 * The feature id for the '<em><b>Objects</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE__OBJECTS = 7;

	/**
	 * The feature id for the '<em><b>Committed</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE__COMMITTED = 8;

	/**
	 * The number of structural features of the '<em>Queued Delete</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE_FEATURE_COUNT = 9;

	/**
	 * The number of operations of the '<em>Queued Delete</em>' class.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	public static final int QUEUED_DELETE_OPERATION_COUNT = 0;

	/**
	 * The meta object id for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionState <em>Partition State</em>}' enum.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionState
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionState()
	 * @generated
	 */
	public static final int PARTITION_STATE = 6;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass bookkeepingEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass modelsEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass modelEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass partitionRecordEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass deleteQueueEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EClass queuedDeleteEClass = null;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	private EEnum partitionStateEEnum = null;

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
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#eNS_URI
	 * @see #init()
	 * @generated
	 */
	private BookkeepingPackage() {
		super(eNS_URI, BookkeepingFactory.eINSTANCE);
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
	 * <p>This method is used to initialize {@link BookkeepingPackage#eINSTANCE} when that field is accessed.
	 * Clients should not invoke it directly. Instead, they should simply access that field to obtain the package.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #eNS_URI
	 * @see #createPackageContents()
	 * @see #initializePackageContents()
	 * @generated
	 */
	public static BookkeepingPackage init() {
		if (isInited) return (BookkeepingPackage)EPackage.Registry.INSTANCE.getEPackage(BookkeepingPackage.eNS_URI);

		// Obtain or create and register package
		Object registeredBookkeepingPackage = EPackage.Registry.INSTANCE.get(eNS_URI);
		BookkeepingPackage theBookkeepingPackage = registeredBookkeepingPackage instanceof BookkeepingPackage ? (BookkeepingPackage)registeredBookkeepingPackage : new BookkeepingPackage();

		isInited = true;

		// Create package meta-data objects
		theBookkeepingPackage.createPackageContents();

		// Initialize created meta-data
		theBookkeepingPackage.initializePackageContents();

		// Mark meta-data to indicate it can't be changed
		theBookkeepingPackage.freeze();

		// Update the registry and return the package
		EPackage.Registry.INSTANCE.put(BookkeepingPackage.eNS_URI, theBookkeepingPackage);
		return theBookkeepingPackage;
	}


	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping <em>Bookkeeping</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Bookkeeping</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping
	 * @generated
	 */
	public EClass getBookkeeping() {
		return bookkeepingEClass;
	}

	/**
	 * Returns the meta object for the containment reference list '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getRecords <em>Records</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the containment reference list '<em>Records</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getRecords()
	 * @see #getBookkeeping()
	 * @generated
	 */
	public EReference getBookkeeping_Records() {
		return (EReference)bookkeepingEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for the reference list '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getRegistered <em>Registered</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the reference list '<em>Registered</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getRegistered()
	 * @see #getBookkeeping()
	 * @generated
	 */
	public EReference getBookkeeping_Registered() {
		return (EReference)bookkeepingEClass.getEStructuralFeatures().get(1);
	}

	/**
	 * Returns the meta object for the reference list '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getHeldForOperation <em>Held For Operation</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the reference list '<em>Held For Operation</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getHeldForOperation()
	 * @see #getBookkeeping()
	 * @generated
	 */
	public EReference getBookkeeping_HeldForOperation() {
		return (EReference)bookkeepingEClass.getEStructuralFeatures().get(2);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getOperations <em>Operations</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Operations</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getOperations()
	 * @see #getBookkeeping()
	 * @generated
	 */
	public EAttribute getBookkeeping_Operations() {
		return (EAttribute)bookkeepingEClass.getEStructuralFeatures().get(3);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getSuspensions <em>Suspensions</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Suspensions</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping#getSuspensions()
	 * @see #getBookkeeping()
	 * @generated
	 */
	public EAttribute getBookkeeping_Suspensions() {
		return (EAttribute)bookkeepingEClass.getEStructuralFeatures().get(4);
	}

	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Models <em>Models</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Models</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Models
	 * @generated
	 */
	public EClass getModels() {
		return modelsEClass;
	}

	/**
	 * Returns the meta object for the containment reference list '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Models#getModels <em>Models</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the containment reference list '<em>Models</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Models#getModels()
	 * @see #getModels()
	 * @generated
	 */
	public EReference getModels_Models() {
		return (EReference)modelsEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model <em>Model</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Model</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Model
	 * @generated
	 */
	public EClass getModel() {
		return modelEClass;
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getId <em>Id</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Id</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getId()
	 * @see #getModel()
	 * @generated
	 */
	public EAttribute getModel_Id() {
		return (EAttribute)modelEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for the reference '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getRoot <em>Root</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the reference '<em>Root</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getRoot()
	 * @see #getModel()
	 * @generated
	 */
	public EReference getModel_Root() {
		return (EReference)modelEClass.getEStructuralFeatures().get(1);
	}

	/**
	 * Returns the meta object for the reference list '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getPartitions <em>Partitions</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the reference list '<em>Partitions</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getPartitions()
	 * @see #getModel()
	 * @generated
	 */
	public EReference getModel_Partitions() {
		return (EReference)modelEClass.getEStructuralFeatures().get(2);
	}

	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord <em>Partition Record</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Partition Record</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord
	 * @generated
	 */
	public EClass getPartitionRecord() {
		return partitionRecordEClass;
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getId <em>Id</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Id</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getId()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EAttribute getPartitionRecord_Id() {
		return (EAttribute)partitionRecordEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getPartition <em>Partition</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Partition</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getPartition()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EAttribute getPartitionRecord_Partition() {
		return (EAttribute)partitionRecordEClass.getEStructuralFeatures().get(1);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getKeyedRoot <em>Keyed Root</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Keyed Root</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getKeyedRoot()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EAttribute getPartitionRecord_KeyedRoot() {
		return (EAttribute)partitionRecordEClass.getEStructuralFeatures().get(2);
	}

	/**
	 * Returns the meta object for the reference '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getModel <em>Model</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the reference '<em>Model</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getModel()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EReference getPartitionRecord_Model() {
		return (EReference)partitionRecordEClass.getEStructuralFeatures().get(3);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getState <em>State</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>State</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getState()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EAttribute getPartitionRecord_State() {
		return (EAttribute)partitionRecordEClass.getEStructuralFeatures().get(4);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getRoot <em>Root</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Root</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getRoot()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EAttribute getPartitionRecord_Root() {
		return (EAttribute)partitionRecordEClass.getEStructuralFeatures().get(5);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getStoreToken <em>Store Token</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Store Token</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getStoreToken()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EAttribute getPartitionRecord_StoreToken() {
		return (EAttribute)partitionRecordEClass.getEStructuralFeatures().get(6);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getVersion <em>Version</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Version</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getVersion()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EAttribute getPartitionRecord_Version() {
		return (EAttribute)partitionRecordEClass.getEStructuralFeatures().get(7);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#isPinned <em>Pinned</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Pinned</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#isPinned()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EAttribute getPartitionRecord_Pinned() {
		return (EAttribute)partitionRecordEClass.getEStructuralFeatures().get(8);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getHolds <em>Holds</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Holds</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getHolds()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EAttribute getPartitionRecord_Holds() {
		return (EAttribute)partitionRecordEClass.getEStructuralFeatures().get(9);
	}

	/**
	 * Returns the meta object for the reference '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContainedIn <em>Contained In</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the reference '<em>Contained In</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContainedIn()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EReference getPartitionRecord_ContainedIn() {
		return (EReference)partitionRecordEClass.getEStructuralFeatures().get(10);
	}

	/**
	 * Returns the meta object for the reference list '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContains <em>Contains</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the reference list '<em>Contains</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContains()
	 * @see #getPartitionRecord()
	 * @generated
	 */
	public EReference getPartitionRecord_Contains() {
		return (EReference)partitionRecordEClass.getEStructuralFeatures().get(11);
	}

	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.DeleteQueue <em>Delete Queue</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Delete Queue</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.DeleteQueue
	 * @generated
	 */
	public EClass getDeleteQueue() {
		return deleteQueueEClass;
	}

	/**
	 * Returns the meta object for the containment reference list '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.DeleteQueue#getDeletes <em>Deletes</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the containment reference list '<em>Deletes</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.DeleteQueue#getDeletes()
	 * @see #getDeleteQueue()
	 * @generated
	 */
	public EReference getDeleteQueue_Deletes() {
		return (EReference)deleteQueueEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for class '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete <em>Queued Delete</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for class '<em>Queued Delete</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete
	 * @generated
	 */
	public EClass getQueuedDelete() {
		return queuedDeleteEClass;
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getUri <em>Uri</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Uri</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getUri()
	 * @see #getQueuedDelete()
	 * @generated
	 */
	public EAttribute getQueuedDelete_Uri() {
		return (EAttribute)queuedDeleteEClass.getEStructuralFeatures().get(0);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getPartitionId <em>Partition Id</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Partition Id</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getPartitionId()
	 * @see #getQueuedDelete()
	 * @generated
	 */
	public EAttribute getQueuedDelete_PartitionId() {
		return (EAttribute)queuedDeleteEClass.getEStructuralFeatures().get(1);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getModelId <em>Model Id</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Model Id</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getModelId()
	 * @see #getQueuedDelete()
	 * @generated
	 */
	public EAttribute getQueuedDelete_ModelId() {
		return (EAttribute)queuedDeleteEClass.getEStructuralFeatures().get(2);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getToken <em>Token</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Token</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getToken()
	 * @see #getQueuedDelete()
	 * @generated
	 */
	public EAttribute getQueuedDelete_Token() {
		return (EAttribute)queuedDeleteEClass.getEStructuralFeatures().get(3);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#isChecked <em>Checked</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Checked</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#isChecked()
	 * @see #getQueuedDelete()
	 * @generated
	 */
	public EAttribute getQueuedDelete_Checked() {
		return (EAttribute)queuedDeleteEClass.getEStructuralFeatures().get(4);
	}

	/**
	 * Returns the meta object for the reference '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getMergedInto <em>Merged Into</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the reference '<em>Merged Into</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getMergedInto()
	 * @see #getQueuedDelete()
	 * @generated
	 */
	public EReference getQueuedDelete_MergedInto() {
		return (EReference)queuedDeleteEClass.getEStructuralFeatures().get(5);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getTargets <em>Targets</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Targets</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getTargets()
	 * @see #getQueuedDelete()
	 * @generated
	 */
	public EAttribute getQueuedDelete_Targets() {
		return (EAttribute)queuedDeleteEClass.getEStructuralFeatures().get(6);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getObjects <em>Objects</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Objects</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getObjects()
	 * @see #getQueuedDelete()
	 * @generated
	 */
	public EAttribute getQueuedDelete_Objects() {
		return (EAttribute)queuedDeleteEClass.getEStructuralFeatures().get(7);
	}

	/**
	 * Returns the meta object for the attribute '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#isCommitted <em>Committed</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for the attribute '<em>Committed</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#isCommitted()
	 * @see #getQueuedDelete()
	 * @generated
	 */
	public EAttribute getQueuedDelete_Committed() {
		return (EAttribute)queuedDeleteEClass.getEStructuralFeatures().get(8);
	}

	/**
	 * Returns the meta object for enum '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionState <em>Partition State</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the meta object for enum '<em>Partition State</em>'.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionState
	 * @generated
	 */
	public EEnum getPartitionState() {
		return partitionStateEEnum;
	}

	/**
	 * Returns the factory that creates the instances of the model.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the factory that creates the instances of the model.
	 * @generated
	 */
	public BookkeepingFactory getBookkeepingFactory() {
		return (BookkeepingFactory)getEFactoryInstance();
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
		bookkeepingEClass = createEClass(BOOKKEEPING);
		createEReference(bookkeepingEClass, BOOKKEEPING__RECORDS);
		createEReference(bookkeepingEClass, BOOKKEEPING__REGISTERED);
		createEReference(bookkeepingEClass, BOOKKEEPING__HELD_FOR_OPERATION);
		createEAttribute(bookkeepingEClass, BOOKKEEPING__OPERATIONS);
		createEAttribute(bookkeepingEClass, BOOKKEEPING__SUSPENSIONS);

		modelsEClass = createEClass(MODELS);
		createEReference(modelsEClass, MODELS__MODELS);

		modelEClass = createEClass(MODEL);
		createEAttribute(modelEClass, MODEL__ID);
		createEReference(modelEClass, MODEL__ROOT);
		createEReference(modelEClass, MODEL__PARTITIONS);

		partitionRecordEClass = createEClass(PARTITION_RECORD);
		createEAttribute(partitionRecordEClass, PARTITION_RECORD__ID);
		createEAttribute(partitionRecordEClass, PARTITION_RECORD__PARTITION);
		createEAttribute(partitionRecordEClass, PARTITION_RECORD__KEYED_ROOT);
		createEReference(partitionRecordEClass, PARTITION_RECORD__MODEL);
		createEAttribute(partitionRecordEClass, PARTITION_RECORD__STATE);
		createEAttribute(partitionRecordEClass, PARTITION_RECORD__ROOT);
		createEAttribute(partitionRecordEClass, PARTITION_RECORD__STORE_TOKEN);
		createEAttribute(partitionRecordEClass, PARTITION_RECORD__VERSION);
		createEAttribute(partitionRecordEClass, PARTITION_RECORD__PINNED);
		createEAttribute(partitionRecordEClass, PARTITION_RECORD__HOLDS);
		createEReference(partitionRecordEClass, PARTITION_RECORD__CONTAINED_IN);
		createEReference(partitionRecordEClass, PARTITION_RECORD__CONTAINS);

		deleteQueueEClass = createEClass(DELETE_QUEUE);
		createEReference(deleteQueueEClass, DELETE_QUEUE__DELETES);

		queuedDeleteEClass = createEClass(QUEUED_DELETE);
		createEAttribute(queuedDeleteEClass, QUEUED_DELETE__URI);
		createEAttribute(queuedDeleteEClass, QUEUED_DELETE__PARTITION_ID);
		createEAttribute(queuedDeleteEClass, QUEUED_DELETE__MODEL_ID);
		createEAttribute(queuedDeleteEClass, QUEUED_DELETE__TOKEN);
		createEAttribute(queuedDeleteEClass, QUEUED_DELETE__CHECKED);
		createEReference(queuedDeleteEClass, QUEUED_DELETE__MERGED_INTO);
		createEAttribute(queuedDeleteEClass, QUEUED_DELETE__TARGETS);
		createEAttribute(queuedDeleteEClass, QUEUED_DELETE__OBJECTS);
		createEAttribute(queuedDeleteEClass, QUEUED_DELETE__COMMITTED);

		// Create enums
		partitionStateEEnum = createEEnum(PARTITION_STATE);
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

		// Initialize classes, features, and operations; add parameters
		initEClass(bookkeepingEClass, Bookkeeping.class, "Bookkeeping", !IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEReference(getBookkeeping_Records(), this.getPartitionRecord(), null, "records", null, 0, -1, Bookkeeping.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, IS_COMPOSITE, !IS_RESOLVE_PROXIES, !IS_UNSETTABLE, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEReference(getBookkeeping_Registered(), this.getPartitionRecord(), null, "registered", null, 0, -1, Bookkeeping.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_COMPOSITE, IS_RESOLVE_PROXIES, !IS_UNSETTABLE, !IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEReference(getBookkeeping_HeldForOperation(), this.getPartitionRecord(), null, "heldForOperation", null, 0, -1, Bookkeeping.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_COMPOSITE, IS_RESOLVE_PROXIES, !IS_UNSETTABLE, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getBookkeeping_Operations(), ecorePackage.getEInt(), "operations", null, 0, 1, Bookkeeping.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getBookkeeping_Suspensions(), ecorePackage.getEInt(), "suspensions", null, 0, 1, Bookkeeping.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		initEClass(modelsEClass, Models.class, "Models", !IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEReference(getModels_Models(), this.getModel(), null, "models", null, 0, -1, Models.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, IS_COMPOSITE, !IS_RESOLVE_PROXIES, !IS_UNSETTABLE, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		initEClass(modelEClass, Model.class, "Model", !IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEAttribute(getModel_Id(), ecorePackage.getEString(), "id", null, 1, 1, Model.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEReference(getModel_Root(), this.getPartitionRecord(), null, "root", null, 0, 1, Model.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_COMPOSITE, IS_RESOLVE_PROXIES, !IS_UNSETTABLE, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEReference(getModel_Partitions(), this.getPartitionRecord(), this.getPartitionRecord_Model(), "partitions", null, 0, -1, Model.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_COMPOSITE, IS_RESOLVE_PROXIES, !IS_UNSETTABLE, !IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		initEClass(partitionRecordEClass, PartitionRecord.class, "PartitionRecord", !IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEAttribute(getPartitionRecord_Id(), ecorePackage.getEString(), "id", null, 1, 1, PartitionRecord.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getPartitionRecord_Partition(), ecorePackage.getEJavaObject(), "partition", null, 0, 1, PartitionRecord.class, IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getPartitionRecord_KeyedRoot(), ecorePackage.getEJavaObject(), "keyedRoot", null, 0, 1, PartitionRecord.class, IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEReference(getPartitionRecord_Model(), this.getModel(), this.getModel_Partitions(), "model", null, 0, 1, PartitionRecord.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_COMPOSITE, IS_RESOLVE_PROXIES, !IS_UNSETTABLE, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getPartitionRecord_State(), this.getPartitionState(), "state", null, 0, 1, PartitionRecord.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getPartitionRecord_Root(), ecorePackage.getEJavaObject(), "root", null, 0, 1, PartitionRecord.class, IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getPartitionRecord_StoreToken(), ecorePackage.getEString(), "storeToken", null, 0, 1, PartitionRecord.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getPartitionRecord_Version(), ecorePackage.getELong(), "version", null, 0, 1, PartitionRecord.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getPartitionRecord_Pinned(), ecorePackage.getEBoolean(), "pinned", null, 0, 1, PartitionRecord.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getPartitionRecord_Holds(), ecorePackage.getEInt(), "holds", null, 0, 1, PartitionRecord.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEReference(getPartitionRecord_ContainedIn(), this.getPartitionRecord(), this.getPartitionRecord_Contains(), "containedIn", null, 0, 1, PartitionRecord.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_COMPOSITE, IS_RESOLVE_PROXIES, !IS_UNSETTABLE, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEReference(getPartitionRecord_Contains(), this.getPartitionRecord(), this.getPartitionRecord_ContainedIn(), "contains", null, 0, -1, PartitionRecord.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_COMPOSITE, IS_RESOLVE_PROXIES, !IS_UNSETTABLE, !IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		initEClass(deleteQueueEClass, DeleteQueue.class, "DeleteQueue", !IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEReference(getDeleteQueue_Deletes(), this.getQueuedDelete(), null, "deletes", null, 0, -1, DeleteQueue.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, IS_COMPOSITE, !IS_RESOLVE_PROXIES, !IS_UNSETTABLE, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		initEClass(queuedDeleteEClass, QueuedDelete.class, "QueuedDelete", !IS_ABSTRACT, !IS_INTERFACE, IS_GENERATED_INSTANCE_CLASS);
		initEAttribute(getQueuedDelete_Uri(), ecorePackage.getEString(), "uri", null, 1, 1, QueuedDelete.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getQueuedDelete_PartitionId(), ecorePackage.getEString(), "partitionId", null, 1, 1, QueuedDelete.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getQueuedDelete_ModelId(), ecorePackage.getEString(), "modelId", null, 1, 1, QueuedDelete.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getQueuedDelete_Token(), ecorePackage.getEString(), "token", null, 0, 1, QueuedDelete.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getQueuedDelete_Checked(), ecorePackage.getEBoolean(), "checked", null, 0, 1, QueuedDelete.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEReference(getQueuedDelete_MergedInto(), this.getPartitionRecord(), null, "mergedInto", null, 0, 1, QueuedDelete.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_COMPOSITE, IS_RESOLVE_PROXIES, !IS_UNSETTABLE, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getQueuedDelete_Targets(), ecorePackage.getEJavaObject(), "targets", null, 0, 1, QueuedDelete.class, IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getQueuedDelete_Objects(), ecorePackage.getEJavaObject(), "objects", null, 0, 1, QueuedDelete.class, IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);
		initEAttribute(getQueuedDelete_Committed(), ecorePackage.getEBoolean(), "committed", null, 0, 1, QueuedDelete.class, !IS_TRANSIENT, !IS_VOLATILE, IS_CHANGEABLE, !IS_UNSETTABLE, !IS_ID, IS_UNIQUE, !IS_DERIVED, IS_ORDERED);

		// Initialize enums and add enum literals
		initEEnum(partitionStateEEnum, PartitionState.class, "PartitionState");
		addEEnumLiteral(partitionStateEEnum, PartitionState.NEW);
		addEEnumLiteral(partitionStateEEnum, PartitionState.LOADED);
		addEEnumLiteral(partitionStateEEnum, PartitionState.EVICTED);
		addEEnumLiteral(partitionStateEEnum, PartitionState.DELETED);
		addEEnumLiteral(partitionStateEEnum, PartitionState.RELEASED);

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
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping <em>Bookkeeping</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Bookkeeping
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getBookkeeping()
		 * @generated
		 */
		public static final EClass BOOKKEEPING = eINSTANCE.getBookkeeping();

		/**
		 * The meta object literal for the '<em><b>Records</b></em>' containment reference list feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference BOOKKEEPING__RECORDS = eINSTANCE.getBookkeeping_Records();

		/**
		 * The meta object literal for the '<em><b>Registered</b></em>' reference list feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference BOOKKEEPING__REGISTERED = eINSTANCE.getBookkeeping_Registered();

		/**
		 * The meta object literal for the '<em><b>Held For Operation</b></em>' reference list feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference BOOKKEEPING__HELD_FOR_OPERATION = eINSTANCE.getBookkeeping_HeldForOperation();

		/**
		 * The meta object literal for the '<em><b>Operations</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute BOOKKEEPING__OPERATIONS = eINSTANCE.getBookkeeping_Operations();

		/**
		 * The meta object literal for the '<em><b>Suspensions</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute BOOKKEEPING__SUSPENSIONS = eINSTANCE.getBookkeeping_Suspensions();

		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Models <em>Models</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Models
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getModels()
		 * @generated
		 */
		public static final EClass MODELS = eINSTANCE.getModels();

		/**
		 * The meta object literal for the '<em><b>Models</b></em>' containment reference list feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference MODELS__MODELS = eINSTANCE.getModels_Models();

		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model <em>Model</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Model
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getModel()
		 * @generated
		 */
		public static final EClass MODEL = eINSTANCE.getModel();

		/**
		 * The meta object literal for the '<em><b>Id</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute MODEL__ID = eINSTANCE.getModel_Id();

		/**
		 * The meta object literal for the '<em><b>Root</b></em>' reference feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference MODEL__ROOT = eINSTANCE.getModel_Root();

		/**
		 * The meta object literal for the '<em><b>Partitions</b></em>' reference list feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference MODEL__PARTITIONS = eINSTANCE.getModel_Partitions();

		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord <em>Partition Record</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord()
		 * @generated
		 */
		public static final EClass PARTITION_RECORD = eINSTANCE.getPartitionRecord();

		/**
		 * The meta object literal for the '<em><b>Id</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute PARTITION_RECORD__ID = eINSTANCE.getPartitionRecord_Id();

		/**
		 * The meta object literal for the '<em><b>Partition</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute PARTITION_RECORD__PARTITION = eINSTANCE.getPartitionRecord_Partition();

		/**
		 * The meta object literal for the '<em><b>Keyed Root</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute PARTITION_RECORD__KEYED_ROOT = eINSTANCE.getPartitionRecord_KeyedRoot();

		/**
		 * The meta object literal for the '<em><b>Model</b></em>' reference feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference PARTITION_RECORD__MODEL = eINSTANCE.getPartitionRecord_Model();

		/**
		 * The meta object literal for the '<em><b>State</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute PARTITION_RECORD__STATE = eINSTANCE.getPartitionRecord_State();

		/**
		 * The meta object literal for the '<em><b>Root</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute PARTITION_RECORD__ROOT = eINSTANCE.getPartitionRecord_Root();

		/**
		 * The meta object literal for the '<em><b>Store Token</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute PARTITION_RECORD__STORE_TOKEN = eINSTANCE.getPartitionRecord_StoreToken();

		/**
		 * The meta object literal for the '<em><b>Version</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute PARTITION_RECORD__VERSION = eINSTANCE.getPartitionRecord_Version();

		/**
		 * The meta object literal for the '<em><b>Pinned</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute PARTITION_RECORD__PINNED = eINSTANCE.getPartitionRecord_Pinned();

		/**
		 * The meta object literal for the '<em><b>Holds</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute PARTITION_RECORD__HOLDS = eINSTANCE.getPartitionRecord_Holds();

		/**
		 * The meta object literal for the '<em><b>Contained In</b></em>' reference feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference PARTITION_RECORD__CONTAINED_IN = eINSTANCE.getPartitionRecord_ContainedIn();

		/**
		 * The meta object literal for the '<em><b>Contains</b></em>' reference list feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference PARTITION_RECORD__CONTAINS = eINSTANCE.getPartitionRecord_Contains();

		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.DeleteQueue <em>Delete Queue</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.DeleteQueue
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getDeleteQueue()
		 * @generated
		 */
		public static final EClass DELETE_QUEUE = eINSTANCE.getDeleteQueue();

		/**
		 * The meta object literal for the '<em><b>Deletes</b></em>' containment reference list feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference DELETE_QUEUE__DELETES = eINSTANCE.getDeleteQueue_Deletes();

		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete <em>Queued Delete</em>}' class.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete()
		 * @generated
		 */
		public static final EClass QUEUED_DELETE = eINSTANCE.getQueuedDelete();

		/**
		 * The meta object literal for the '<em><b>Uri</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute QUEUED_DELETE__URI = eINSTANCE.getQueuedDelete_Uri();

		/**
		 * The meta object literal for the '<em><b>Partition Id</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute QUEUED_DELETE__PARTITION_ID = eINSTANCE.getQueuedDelete_PartitionId();

		/**
		 * The meta object literal for the '<em><b>Model Id</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute QUEUED_DELETE__MODEL_ID = eINSTANCE.getQueuedDelete_ModelId();

		/**
		 * The meta object literal for the '<em><b>Token</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute QUEUED_DELETE__TOKEN = eINSTANCE.getQueuedDelete_Token();

		/**
		 * The meta object literal for the '<em><b>Checked</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute QUEUED_DELETE__CHECKED = eINSTANCE.getQueuedDelete_Checked();

		/**
		 * The meta object literal for the '<em><b>Merged Into</b></em>' reference feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EReference QUEUED_DELETE__MERGED_INTO = eINSTANCE.getQueuedDelete_MergedInto();

		/**
		 * The meta object literal for the '<em><b>Targets</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute QUEUED_DELETE__TARGETS = eINSTANCE.getQueuedDelete_Targets();

		/**
		 * The meta object literal for the '<em><b>Objects</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute QUEUED_DELETE__OBJECTS = eINSTANCE.getQueuedDelete_Objects();

		/**
		 * The meta object literal for the '<em><b>Committed</b></em>' attribute feature.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @generated
		 */
		public static final EAttribute QUEUED_DELETE__COMMITTED = eINSTANCE.getQueuedDelete_Committed();

		/**
		 * The meta object literal for the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionState <em>Partition State</em>}' enum.
		 * <!-- begin-user-doc -->
		 * <!-- end-user-doc -->
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionState
		 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionState()
		 * @generated
		 */
		public static final EEnum PARTITION_STATE = eINSTANCE.getPartitionState();

	}

} //BookkeepingPackage
